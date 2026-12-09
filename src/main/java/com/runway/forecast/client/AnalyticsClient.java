
package com.runway.forecast.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.runway.forecast.client.ForecastContract.BacktestRequest;
import com.runway.forecast.client.ForecastContract.BacktestResponse;
import com.runway.forecast.client.ForecastContract.ForecastRequest;
import com.runway.forecast.client.ForecastContract.ForecastResponse;
import com.runway.forecast.client.ForecastContract.ScenarioRequest;
import com.runway.forecast.client.ForecastContract.ScenarioResponse;

@Component
public class AnalyticsClient {

    private static final int MAX_REQUEST_BYTES = 1_048_576;

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String token;

    public AnalyticsClient(
            RestClient.Builder builder,
            ObjectMapper objectMapper,
            @Value("${runway.analytics.base-url:http://127.0.0.1:8091}")
            String baseUrl,
            @Value("${runway.analytics.token:}")
            String token,
            @Value("${runway.analytics.token-file:${user.home}/.runway/analytics.token}")
            String tokenFile,
            @Value("${runway.analytics.connect-timeout:2s}")
            Duration connectTimeout,
            @Value("${runway.analytics.read-timeout:20s}")
            Duration readTimeout) {

        this.token = resolveToken(token, tokenFile);
        this.objectMapper = Objects.requireNonNull(objectMapper);

        SimpleClientHttpRequestFactory requestFactory =
                new SimpleClientHttpRequestFactory();

        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);

        this.restClient = builder
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public ForecastResponse forecast(ForecastRequest request) {

        requireToken("Forecasting");
        validateRequestSize(request, "Forecasting");

        try {
            ForecastResponse response = restClient.post()
                    .uri("/api/v1/forecast")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .body(request)
                    .retrieve()
                    .body(ForecastResponse.class);

            return Objects.requireNonNull(
                    response,
                    "Analytics service returned an empty forecast response.");

        } catch (RestClientResponseException exception) {
            throw translateResponseException("Forecasting", exception);

        } catch (RestClientException | NullPointerException exception) {
            throw new AnalyticsUnavailableException(
                    "Forecasting is temporarily unavailable. "
                    + "Start the local analytics service and verify its token.",
                    exception);
        }
    }

    public BacktestResponse backtest(BacktestRequest request) {

        requireToken("Backtesting");
        validateRequestSize(request, "Backtesting");

        try {
            BacktestResponse response = restClient.post()
                    .uri("/api/v1/backtest")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .body(request)
                    .retrieve()
                    .body(BacktestResponse.class);

            return Objects.requireNonNull(
                    response,
                    "Analytics service returned an empty backtest response.");

        } catch (RestClientResponseException exception) {
            throw translateResponseException("Backtesting", exception);

        } catch (RestClientException | NullPointerException exception) {
            throw new AnalyticsUnavailableException(
                    "Backtesting is temporarily unavailable. "
                    + "Verify that the local analytics service is running.",
                    exception);
        }
    }

    public ScenarioResponse scenario(ScenarioRequest request) {

        requireToken("Scenario analysis");
        validateRequestSize(request, "Scenario analysis");

        try {
            ScenarioResponse response = restClient.post()
                    .uri("/api/v1/scenario")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .body(request)
                    .retrieve()
                    .body(ScenarioResponse.class);

            return Objects.requireNonNull(
                    response,
                    "Analytics service returned an empty scenario response.");

        } catch (RestClientResponseException exception) {
            throw translateResponseException(
                    "Scenario analysis",
                    exception);

        } catch (RestClientException | NullPointerException exception) {
            throw new AnalyticsUnavailableException(
                    "Scenario analysis is temporarily unavailable. "
                    + "Verify that the local analytics service is running.",
                    exception);
        }
    }

    private static String resolveToken(
            String environmentToken,
            String tokenFile) {

        String resolved = environmentToken == null
                ? ""
                : environmentToken.trim();

        if (tokenFile != null && !tokenFile.isBlank()) {
            Path path = Path.of(tokenFile.trim());

            if (Files.isRegularFile(path)) {
                try {
                    resolved = Files.readString(
                            path,
                            StandardCharsets.UTF_8).trim();

                } catch (IOException exception) {
                    throw new IllegalStateException(
                            "Could not read the local analytics token file.",
                            exception);
                }
            }
        }

        if (resolved.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalStateException(
                    "The analytics token contains whitespace. "
                    + "Check the token file or environment setting.");
        }

        return resolved;
    }

    private void requireToken(String operation) {

        if (token.isBlank()) {
            throw new AnalyticsUnavailableException(
                    operation
                    + " is unavailable: the analytics service token "
                    + "is not configured.");
        }
    }

    private void validateRequestSize(
            Object request,
            String operation) {

        Objects.requireNonNull(
                request,
                operation + " request must not be null.");

        final byte[] payload;

        try {
            payload = objectMapper.writeValueAsBytes(request);

        } catch (JsonProcessingException exception) {
            throw new AnalyticsUnavailableException(
                    operation + " request could not be serialized.",
                    exception);
        }

        if (payload.length > MAX_REQUEST_BYTES) {
            throw new AnalyticsRequestTooLargeException(
                    operation
                    + " request exceeds the 1 MiB analytics service limit.");
        }
    }

    private AnalyticsUnavailableException translateResponseException(
            String operation,
            RestClientResponseException exception) {

        if (exception.getStatusCode().value() == 413) {
            return new AnalyticsRequestTooLargeException(
                    operation
                    + " request exceeds the 1 MiB analytics service limit.",
                    exception);
        }

        return new AnalyticsUnavailableException(
                operation
                + " is temporarily unavailable. "
                + "Verify that the local analytics service is running.",
                exception);
    }
}
