package com.runway.forecast.client;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.runway.forecast.client.ForecastContract.ForecastRequest;
import com.runway.forecast.client.ForecastContract.IncomeStreamInput;
import com.runway.forecast.client.ForecastContract.VariableSpendingHistory;

class ForecastContractSerializationTest {

    @Test
    void shouldSerializeHistoricalIncomeSamplesUsingPythonContractFieldName()
            throws Exception {

        IncomeStreamInput income = new IncomeStreamInput(
                10000L,
                30,
                LocalDate.of(2025, 2, 15),
                0.10,
                0.0,
                85,
                List.of(12500L, 9500L));

        ForecastRequest request = new ForecastRequest(
                "1",
                "INR",
                LocalDate.of(2025, 2, 1),
                500000L,
                90,
                2000,
                123456L,
                List.of(income),
                List.of(),
                new VariableSpendingHistory(30, List.of()),
                List.of(),
                1.10,
                1.10);

        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule());

        JsonNode json = mapper.readTree(
                mapper.writeValueAsString(request));

        JsonNode samples = json
                .path("incomeStreams")
                .get(0)
                .path("amountSamplesMinor");

        assertThat(samples.isArray()).isTrue();

        assertThat(samples)
                .extracting(JsonNode::longValue)
                .containsExactly(12500L, 9500L);

        assertThat(json.path("incomeStreams").get(0)
                .has("amount_samples_minor"))
                .isFalse();
    }
}