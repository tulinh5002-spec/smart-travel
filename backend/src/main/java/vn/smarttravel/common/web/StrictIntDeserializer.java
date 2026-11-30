package vn.smarttravel.common.web;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Chỉ nhận số nguyên JSON (`4`): Jackson mặc định ép `4.7` → 4 và `"4"` → 4 mà không báo.
 * Sai kiểu → HttpMessageNotReadableException → 400 VALIDATION_ERROR. `null` vẫn để @NotNull xử lý.
 */
public class StrictIntDeserializer extends ValueDeserializer<Integer> {

    @Override
    public Integer deserialize(JsonParser p, DeserializationContext ctxt) {
        if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
            return (Integer) ctxt.handleUnexpectedToken(Integer.class, p);
        }
        return p.getIntValue();
    }
}
