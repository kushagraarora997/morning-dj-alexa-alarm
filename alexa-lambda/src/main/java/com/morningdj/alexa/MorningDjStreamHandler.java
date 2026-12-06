package com.morningdj.alexa;

import com.amazon.ask.Skill;
import com.amazon.ask.SkillStreamHandler;
import com.amazon.ask.builder.CustomSkillBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.morningdj.alexa.MorningDjSkillService.SaveClients;
import com.morningdj.alexa.StandardControlHandlers.HelpAndFallbackHandler;
import com.morningdj.alexa.StandardControlHandlers.LifecycleNoOpHandler;
import com.morningdj.alexa.StandardControlHandlers.PauseOrStopHandler;
import com.morningdj.alexa.StandardControlHandlers.ResumeHandler;
import com.morningdj.alexa.StandardControlHandlers.SystemExceptionHandler;
import com.morningdj.core.aws.AwsClientsFactory;
import com.morningdj.core.aws.AwsRuntimeConfigLoader;
import com.morningdj.core.aws.DynamoDbTrackRepository;
import com.morningdj.core.aws.DynamoTableClient;
import com.morningdj.core.aws.ParameterStoreReader;
import com.morningdj.core.domain.SlateDateResolver;
import com.morningdj.core.http.ResilientHttpClient;
import com.morningdj.core.notify.TelegramConfig;
import com.morningdj.core.notify.TelegramNotificationSender;
import com.morningdj.core.port.NotificationSender;
import com.morningdj.core.preview.ChainedPreviewResolver;
import com.morningdj.core.state.SlotTransitionStateMachine;
import com.morningdj.core.youtube.YouTubeConfig;
import com.morningdj.core.youtube.YouTubeHttpFeedbackWriter;
import com.morningdj.core.youtube.YouTubeOAuthClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.ssm.SsmClient;

import java.time.Clock;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * AWS Lambda entry point for the private Morning DJ Alexa Custom Skill (ASK SDK v2).
 */
public final class MorningDjStreamHandler extends SkillStreamHandler {

    public static final String ENV_SKILL_ID = "MORNING_DJ_SKILL_ID";

    private static final Clock SHARED_CLOCK = Clock.systemUTC();
    private static final ObjectMapper SHARED_MAPPER = new ObjectMapper();
    private static final ResilientHttpClient SHARED_HTTP = new ResilientHttpClient();

    private static final class LazyAwsClients {
        private static final DynamoDbClient DYNAMO = AwsClientsFactory.createDynamoDbClient();
        private static final SsmClient SSM = AwsClientsFactory.createSsmClient();
    }

    /**
     * Default no-arg constructor required by the AWS Lambda Java runtime.
     */
    public MorningDjStreamHandler() {
        this(createProductionSkill());
    }

    /**
     * Test constructor accepting an explicit pre-wired ASK {@link Skill}.
     */
    MorningDjStreamHandler(Skill skill) {
        super(skill);
    }

    /**
     * Builds an ASK SDK v2 {@link Skill} registering all Morning DJ AudioPlayer and voice handlers.
     */
    public static Skill buildSkill(MorningDjSkillService service, Optional<String> skillId) {
        CustomSkillBuilder builder = new CustomSkillBuilder()
                .addRequestHandler(new LaunchRequestHandler(service))
                .addRequestHandler(new PlaybackNearlyFinishedHandler(service))
                .addRequestHandler(new NextOrChangeSongHandler(service))
                .addRequestHandler(new SaveSongHandler(service))
                .addRequestHandler(new PlaybackFailedHandler(service))
                .addRequestHandler(new ResumeHandler(service))
                .addRequestHandler(new PauseOrStopHandler())
                .addRequestHandler(new HelpAndFallbackHandler(service))
                .addRequestHandler(new LifecycleNoOpHandler())
                .addRequestHandler(new SystemExceptionHandler())
                .addExceptionHandler(new MorningDjExceptionHandler());
        skillId.filter(id -> !id.isBlank()).ifPresent(id -> builder.withSkillId(id.trim()));
        return builder.build();
    }

    private static Skill createProductionSkill() {
        ParameterStoreReader parameterReader = ParameterStoreReader.usingSsmClient(LazyAwsClients.SSM);
        AwsRuntimeConfigLoader configLoader = new AwsRuntimeConfigLoader(System.getenv(), Optional.of(parameterReader));

        String tableName = configLoader.loadTableName();
        DynamoDbTrackRepository repository = new DynamoDbTrackRepository(
                DynamoTableClient.usingSdkClient(LazyAwsClients.DYNAMO),
                tableName,
                SHARED_MAPPER,
                SHARED_CLOCK
        );

        Supplier<SaveClients> saveClientsSupplier = () -> {
            YouTubeConfig youtubeConfig = configLoader.loadYouTubeConfig();
            TelegramConfig telegramConfig = configLoader.loadTelegramConfig();
            NotificationSender notifier = new TelegramNotificationSender(telegramConfig, SHARED_HTTP, SHARED_MAPPER);
            YouTubeOAuthClient oauthClient = new YouTubeOAuthClient(
                    youtubeConfig,
                    SHARED_HTTP,
                    SHARED_MAPPER,
                    SHARED_CLOCK,
                    Optional.of(notifier)
            );
            YouTubeHttpFeedbackWriter feedbackWriter = new YouTubeHttpFeedbackWriter(
                    youtubeConfig,
                    oauthClient,
                    SHARED_HTTP,
                    SHARED_MAPPER,
                    Optional.of(repository)
            );
            return new SaveClients(feedbackWriter, notifier, youtubeConfig.targetPlaylistName());
        };

        MorningDjSkillService service = new MorningDjSkillService(
                repository,
                repository,
                ChainedPreviewResolver.ofDefaults(SHARED_HTTP, SHARED_MAPPER),
                new SlotTransitionStateMachine(),
                new SlateDateResolver(SHARED_CLOCK),
                SHARED_CLOCK,
                saveClientsSupplier
        );

        Optional<String> configuredSkillId = Optional.ofNullable(System.getenv(ENV_SKILL_ID))
                .map(String::trim)
                .filter(id -> !id.isEmpty());
        return buildSkill(service, configuredSkillId);
    }
}
