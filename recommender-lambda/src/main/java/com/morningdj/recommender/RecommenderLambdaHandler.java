package com.morningdj.recommender;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.core.aws.AwsClientsFactory;
import com.morningdj.core.aws.AwsRuntimeConfigLoader;
import com.morningdj.core.aws.DynamoDbTrackRepository;
import com.morningdj.core.aws.DynamoTableClient;
import com.morningdj.core.aws.ParameterStoreReader;
import com.morningdj.core.discovery.AntiAiFilter;
import com.morningdj.core.discovery.LastFmConfig;
import com.morningdj.core.discovery.LastFmDiscoveryClient;
import com.morningdj.core.discovery.MusicBrainzClient;
import com.morningdj.core.discovery.MusicBrainzConfig;
import com.morningdj.core.domain.SlateDateResolver;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.notify.TelegramConfig;
import com.morningdj.core.notify.TelegramNotificationSender;
import com.morningdj.core.port.NotificationSender;
import com.morningdj.core.port.PreviewResolver;
import com.morningdj.core.preview.ChainedPreviewResolver;
import com.morningdj.core.recommender.RecommenderConfig;
import com.morningdj.core.recommender.RecommenderEngine;
import com.morningdj.core.youtube.YouTubeConfig;
import com.morningdj.core.youtube.YouTubeHttpFeedbackWriter;
import com.morningdj.core.youtube.YouTubeLibraryReader;
import com.morningdj.core.youtube.YouTubeOAuthClient;
import com.morningdj.recommender.RecommenderOrchestrator.NightlyRunResult;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.ssm.SsmClient;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * AWS Lambda entry point triggered nightly by EventBridge Scheduler.
 *
 * <p>Stateless HTTP/AWS SDK clients are initialized once for Lambda SnapStart, while SSM secrets,
 * OAuth tokens, and dates are resolved freshly per invocation to avoid stale state across snapshots.</p>
 */
public final class RecommenderLambdaHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private static final Clock SHARED_CLOCK = Clock.systemUTC();
    private static final ObjectMapper SHARED_MAPPER = new ObjectMapper();
    private static final ResilientHttpClient SHARED_HTTP = new ResilientHttpClient();

    private static final class LazyAwsClients {
        private static final DynamoDbClient DYNAMO = AwsClientsFactory.createDynamoDbClient();
        private static final SsmClient SSM = AwsClientsFactory.createSsmClient();
    }

    private final Supplier<RecommenderOrchestrator> orchestratorFactory;

    /**
     * Default no-arg constructor required by the AWS Lambda Java runtime.
     */
    public RecommenderLambdaHandler() {
        this(RecommenderLambdaHandler::buildRuntimeOrchestrator);
    }

    /**
     * Test constructor injecting a deterministic {@link RecommenderOrchestrator} factory.
     */
    RecommenderLambdaHandler(Supplier<RecommenderOrchestrator> orchestratorFactory) {
        this.orchestratorFactory = Objects.requireNonNull(orchestratorFactory, "orchestratorFactory must not be null");
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> event, Context context) {
        String trigger = extractTrigger(event, context);
        NightlyRunResult result = orchestratorFactory.get().runNightly(trigger);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "OK");
        response.put("trigger", trigger);
        response.put("slateDate", result.slateDate().toString());
        response.put("newlyGenerated", result.newlyGenerated());
        response.put("seedCount", result.seedCount());
        response.put("primaryTrackKey", result.primaryTrackKey());
        response.put("backup2TrackKey", result.backup2TrackKey());
        response.put("backup3TrackKey", result.backup3TrackKey());
        return response;
    }

    private static String extractTrigger(Map<String, Object> event, Context context) {
        if (event != null) {
            Object explicit = event.get("trigger");
            if (explicit instanceof String str && !str.isBlank()) {
                return str.trim();
            }
            Object source = event.get("source");
            if (source instanceof String str && !str.isBlank()) {
                return str.trim();
            }
        }
        if (context != null && context.getAwsRequestId() != null && !context.getAwsRequestId().isBlank()) {
            return "lambda-" + context.getAwsRequestId();
        }
        return "eventbridge-scheduler";
    }

    private static RecommenderOrchestrator buildRuntimeOrchestrator() {
        ParameterStoreReader parameterReader = ParameterStoreReader.usingSsmClient(LazyAwsClients.SSM);
        AwsRuntimeConfigLoader configLoader = new AwsRuntimeConfigLoader(System.getenv(), Optional.of(parameterReader));

        String tableName = configLoader.loadTableName();
        TelegramConfig telegramConfig = configLoader.loadTelegramConfig();
        LastFmConfig lastFmConfig = configLoader.loadLastFmConfig();
        YouTubeConfig youtubeConfig = configLoader.loadYouTubeConfig();

        NotificationSender notifier = new TelegramNotificationSender(telegramConfig, SHARED_HTTP, SHARED_MAPPER);
        DynamoDbTrackRepository repository = new DynamoDbTrackRepository(
                DynamoTableClient.usingSdkClient(LazyAwsClients.DYNAMO),
                tableName,
                SHARED_MAPPER,
                SHARED_CLOCK
        );

        PreviewResolver previewResolver = ChainedPreviewResolver.ofDefaults(SHARED_HTTP, SHARED_MAPPER);
        YouTubeOAuthClient oauthClient = new YouTubeOAuthClient(
                youtubeConfig,
                SHARED_HTTP,
                SHARED_MAPPER,
                SHARED_CLOCK,
                Optional.of(notifier)
        );
        YouTubeLibraryReader libraryReader = new YouTubeLibraryReader(
                youtubeConfig,
                oauthClient,
                SHARED_HTTP,
                SHARED_MAPPER
        );
        YouTubeHttpFeedbackWriter feedbackWriter = new YouTubeHttpFeedbackWriter(
                youtubeConfig,
                oauthClient,
                SHARED_HTTP,
                SHARED_MAPPER,
                Optional.of(repository)
        );

        AntiAiFilter antiAiFilter = new AntiAiFilter(
                previewResolver,
                new MusicBrainzClient(MusicBrainzConfig.defaults(), SHARED_HTTP, SHARED_MAPPER)
        );
        RecommenderEngine engine = new RecommenderEngine(
                new LastFmDiscoveryClient(lastFmConfig, SHARED_HTTP, SHARED_MAPPER),
                antiAiFilter,
                repository,
                repository,
                new SlateDateResolver(SHARED_CLOCK),
                SHARED_CLOCK,
                Optional.of(feedbackWriter),
                RecommenderConfig.defaults()
        );

        return new RecommenderOrchestrator(
                new YouTubeTasteSeedSource(libraryReader, previewResolver),
                engine,
                notifier
        );
    }
}
