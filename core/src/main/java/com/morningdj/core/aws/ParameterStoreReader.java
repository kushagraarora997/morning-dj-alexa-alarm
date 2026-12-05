package com.morningdj.core.aws;

import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.GetParameterRequest;
import software.amazon.awssdk.services.ssm.model.ParameterNotFoundException;

import java.util.Objects;
import java.util.Optional;

/**
 * Abstraction for reading runtime configuration/secrets from AWS SSM Parameter Store.
 */
@FunctionalInterface
public interface ParameterStoreReader {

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
            try {
                String value = ssmClient.getParameter(GetParameterRequest.builder()
                                .name(name.trim())
                                .withDecryption(decrypt)
                                .build())
                        .parameter()
                        .value();
                return (value == null || value.isBlank()) ? Optional.empty() : Optional.of(value.trim());
            } catch (ParameterNotFoundException notFound) {
                return Optional.empty();
            }
        };
    }
}
