package com.runway.forecast.client;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.runway.forecast.client.ForecastContract.ExpenseObservation;
import com.runway.forecast.client.ForecastContract.ForecastRequest;
import com.runway.forecast.client.ForecastContract.ForecastResponse;
import com.runway.forecast.client.ForecastContract.IncomeStreamInput;
import com.runway.forecast.client.ForecastContract.VariableSpendingHistory;
import com.sun.net.httpserver.HttpServer;

class AnalyticsClientHttpIntegrationTest {

    @Test
    void sendsIncomeSamplesAndBearerTokenAndReadsForecastResponse() throws Exception {
        AtomicReference<String> receivedAuthorization = new AtomicReference<>();
        AtomicReference<String> receivedBody = new AtomicReference<>();

        HttpServer server = HttpServer.create(
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);

        server.createContext("/api/v1/forecast", exchange -> {
            receivedAuthorization.set(
                    exchange.getRequestHeaders().getFirst("Authorization"));

            receivedBody.set(new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));

            byte[] response = """
                    {
                      "contractVersion": "1",
                      "currencyCode": "INR",
                      "serviceStatus": "SUCCESS",
                      "simulationRuns": 2000,
                      "seed": 20261206,
                      "assumptions": ["Synthetic integration-test response"],
                      "points": [
                        {"dayOffset": 0, "forecastDate": "2026-12-06", "p10Minor": 900000, "p50Minor": 1000000, "p90Minor": 1100000},
                        {"dayOffset": 1, "forecastDate": "2026-12-07", "p10Minor": 890000, "p50Minor": 1010000, "p90Minor": 1120000}
                      ]
                    }
                    """.getBytes(StandardCharsets.UTF_8);

            exchange.getResponseHeaders().set("Content-Type", "application/json");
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

            ForecastRequest request = new ForecastRequest(
                    "1",
                    "INR",
                    LocalDate.of(2026, 12, 6),
                    1_000_000L,
                    30,
                    2_000,
                    20_261_206L,
                    List.of(new IncomeStreamInput(
                            985_000L,
                            22,
                            LocalDate.of(2026, 12, 17),
                            0.20,
                            1.0,
                            69,
                            List.of(900_000L, 985_000L))),
                    List.of(),
                    new VariableSpendingHistory(
                            30, List.<ExpenseObservation>of()),
                    List.of(),
                    1.10,
                    1.10);

            ForecastResponse response = client.forecast(request);

            assertThat(receivedAuthorization.get())
                    .isEqualTo("Bearer test-token-only");

            assertThat(receivedBody.get())
                    .contains("\"amountSamplesMinor\":[900000,985000]");

            assertThat(receivedBody.get())
                    .contains("\"contractVersion\":\"1\"");

            assertThat(receivedBody.get())
                    .contains("\"asOfDate\":\"2026-12-06\"");

            assertThat(response.contractVersion()).isEqualTo("1");
            assertThat(response.currencyCode()).isEqualTo("INR");
            assertThat(response.serviceStatus()).isEqualTo("SUCCESS");
            assertThat(response.simulationRuns()).isEqualTo(2_000);
            assertThat(response.seed()).isEqualTo(20_261_206L);
            assertThat(response.points()).hasSize(2);

            assertThat(response.points().get(1).p50Minor())
                    .isEqualTo(1_010_000L);

        } finally {
            server.stop(0);
        }
    }
}