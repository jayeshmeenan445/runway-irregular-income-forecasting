package com.runway.forecast.client;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.runway.forecast.client.ForecastContract.BacktestObservation;
import com.runway.forecast.client.ForecastContract.BacktestOriginInput;
import com.runway.forecast.client.ForecastContract.BacktestRequest;
import com.runway.forecast.client.ForecastContract.BacktestResponse;
import com.runway.forecast.client.ForecastContract.ForecastRequest;
import com.runway.forecast.client.ForecastContract.VariableSpendingHistory;
import com.sun.net.httpserver.HttpServer;

class AnalyticsBacktestHttpIntegrationTest {

    @Test
    void sendsBacktestRequestAndBearerTokenAndReadsResponse() throws Exception {
        AtomicReference<String> receivedAuthorization = new AtomicReference<>();
        AtomicReference<String> receivedBody = new AtomicReference<>();
        AtomicReference<String> receivedPath = new AtomicReference<>();

        HttpServer server = HttpServer.create(
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);

        server.createContext("/api/v1/backtest", exchange -> {
            receivedAuthorization.set(
                    exchange.getRequestHeaders().getFirst("Authorization"));

            receivedPath.set(exchange.getRequestURI().getPath());

            receivedBody.set(new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));

            byte[] response = """
                    {
                      "contractVersion": "1",
                      "currencyCode": "INR",
                      "serviceStatus": "SUCCESS",
                      "origins": [
                        {
                          "originDate": "2026-01-01",
                          "horizonDays": 90,
                          "observations": 90,
                          "coveredObservations": 72,
                          "coveragePercent": 80.0,
                          "maeMinor": 12500
                        },
                        {
                          "originDate": "2026-02-01",
                          "horizonDays": 90,
                          "observations": 90,
                          "coveredObservations": 72,
                          "coveragePercent": 80.0,
                          "maeMinor": 15000
                        }
                      ],
                      "observations": 180,
                      "coveredObservations": 144,
                      "coveragePercent": 80.0,
                      "maeMinor": 13750
                    }
                    """.getBytes(StandardCharsets.UTF_8);

            exchange.getResponseHeaders().set(
                    "Content-Type", "application/json");

            exchange.sendResponseHeaders(200, response.length);

            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });

        server.start();

        try {
            ObjectMapper objectMapper = new ObjectMapper()
                    .registerModule(new JavaTimeModule())
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

            RestClient.Builder builder = RestClient.builder();

            builder.messageConverters(converters -> {
                converters.clear();
                converters.add(
                        new MappingJackson2HttpMessageConverter(objectMapper));
            });

            AnalyticsClient client = new AnalyticsClient(
        builder,
        objectMapper,
        "http://127.0.0.1:" + server.getAddress().getPort(),
        "test-token-only",
        "",
        Duration.ofSeconds(2),
        Duration.ofSeconds(2));

            BacktestRequest request = createRequest();

            BacktestResponse response = client.backtest(request);

            assertThat(receivedPath.get())
                    .isEqualTo("/api/v1/backtest");

            assertThat(receivedAuthorization.get())
                    .isEqualTo("Bearer test-token-only");

            assertThat(receivedBody.get())
                    .contains("\"contractVersion\":\"1\"");

            assertThat(receivedBody.get())
                    .contains("\"actualBalances\"");

            assertThat(receivedBody.get())
                    .contains("\"actualBalanceMinor\":1000100");

            assertThat(receivedBody.get())
                    .contains("\"asOfDate\":\"2026-01-01\"");

            assertThat(response.contractVersion()).isEqualTo("1");
            assertThat(response.currencyCode()).isEqualTo("INR");
            assertThat(response.serviceStatus()).isEqualTo("SUCCESS");

            assertThat(response.origins()).hasSize(2);
            assertThat(response.observations()).isEqualTo(180);
            assertThat(response.coveredObservations()).isEqualTo(144);
            assertThat(response.coveragePercent()).isEqualTo(80.0);
            assertThat(response.maeMinor()).isEqualTo(13750L);

            assertThat(response.origins().get(0).originDate())
                    .isEqualTo(LocalDate.of(2026, 1, 1));

            assertThat(response.origins().get(1).maeMinor())
                    .isEqualTo(15000L);

        } finally {
            server.stop(0);
        }
    }

    private BacktestRequest createRequest() {
        return new BacktestRequest(
                "1",
                "INR",
                List.of(
                        createOrigin(LocalDate.of(2026, 1, 1)),
                        createOrigin(LocalDate.of(2026, 2, 1))
                )
        );
    }

    private BacktestOriginInput createOrigin(LocalDate asOfDate) {
        ForecastRequest forecastRequest = new ForecastRequest(
                "1",
                "INR",
                asOfDate,
                1_000_000L,
                90,
                500,
                20261206L,
                List.of(),
                List.of(),
                new VariableSpendingHistory(180, List.of()),
                List.of(),
                1.10,
                1.10
        );

        List<BacktestObservation> actualBalances = new ArrayList<>();

        for (int day = 1; day <= 90; day++) {
            actualBalances.add(new BacktestObservation(
                    asOfDate.plusDays(day),
                    1_000_000L + (day * 100L)
            ));
        }

        return new BacktestOriginInput(
                forecastRequest,
                List.copyOf(actualBalances)
        );
    }
}