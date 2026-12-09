package com.runway.forecast.client;

public class AnalyticsRequestTooLargeException
        extends AnalyticsUnavailableException {

    public AnalyticsRequestTooLargeException(String message) {
        super(message);
    }

    public AnalyticsRequestTooLargeException(
            String message,
            Throwable cause) {
        super(message, cause);
    }
}