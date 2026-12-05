package com.morningdj.core.aws;

import com.morningdj.core.util.LogDiagnostics;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.GetParameterRequest;
import software.amazon.awssdk.services.ssm.model.ParameterNotFoundException;
import software.amazon.awssdk.services.ssm.model.SsmException;

import java.util.Objects;
import java.util.Optional;

/**
 * Abstraction for reading runtime configuration/secrets from AWS SSM Parameter Store.
 */
@FunctionalInterface
public interface ParameterStoreReader {

    System.Logger LOGGER = System.getLogger(ParameterStoreReader.class.getName());

    /**
     * Reads parameter {@code name} (optionally decrypting SecureString), returning empty if missing.
     */
    Optional<String> getParameter(String name, boolean withDecryption);

    /**
     * Backs {@link ParameterStoreReader} with an AWS SDK v2 {@link SsmClient}.
     */
    static ParameterStoreReader usingSsmClient(SsmClient ssmClient) {
        Objects.requireNonNull(ssmClient, "ssmClient must not be null");
        return (name, decrypt) -> {
            if (name == null || name.isBlank()) {
                return Optional.empty();
            }
            String trimmedName = name.trim();
            try {
                String value = ssmClient.getParameter(GetParameterRequest.builder()
                                .name(trimmedName)
                                .withDecryption(decrypt)
                                .build())
                        .parameter()
                        .value();
                return (value == null || value.isBlank()) ? Optional.empty() : Optional.of(value.trim());
            } catch (ParameterNotFoundException notFound) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "[MDJ-SSM-NOT-FOUND] parameter={0}", trimmedName);
                return Optional.empty();
            } catch (SsmException ex) {
                LOGGER.log(System.Logger.Level.ERROR,
                        "[MDJ-SSM-ERROR] parameter={0} status={1} err={2}",
                        trimmedName, ex.statusCode(), LogDiagnostics.describeException(ex));
                throw ex;
            }
        };
    }
}
