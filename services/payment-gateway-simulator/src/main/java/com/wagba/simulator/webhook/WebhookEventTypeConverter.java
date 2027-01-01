package com.wagba.simulator.webhook;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class WebhookEventTypeConverter implements AttributeConverter<WebhookEventType, String> {

    @Override
    public String convertToDatabaseColumn(WebhookEventType type) {
        return type == null ? null : type.value();
    }

    @Override
    public WebhookEventType convertToEntityAttribute(String value) {
        return value == null ? null : WebhookEventType.fromValue(value);
    }
}