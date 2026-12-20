package io.github.ralfbattenfeld.maven.site.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

class JsonTest {

    @Test
    void parsesObjectsAndArrays() {
        Object parsed = Json.parse("""
                {"a": 1, "b": [true, false, null], "c": {"d": "x"}}
                """);
        assertTrue(parsed instanceof Map);
        Map<?, ?> object = (Map<?, ?>) parsed;
        assertEquals(1L, object.get("a"));
        assertEquals(java.util.Arrays.asList(Boolean.TRUE, Boolean.FALSE, null), object.get("b"));
        assertEquals(Map.of("d", "x"), object.get("c"));
    }

    @Test
    void parsesNumbers() {
        assertEquals(42L, Json.parse("42"));
        assertEquals(-7L, Json.parse("-7"));
        assertEquals(1.5, (Double) Json.parse("1.5"), 0.0001);
        assertEquals(2e3, (Double) Json.parse("2E3"), 0.0001);
    }

    @Test
    void parsesStringEscapes() {
        assertEquals("a\"b\\c\nd\te\u00e9", Json.parse("\"a\\\"b\\\\c\\nd\\te\\u00e9\""));
        assertEquals("/", Json.parse("\"\\/\""));
    }

    @Test
    void parsesNull() {
        assertNull(Json.parse("null"));
    }

    @Test
    void rejectsMalformedInput() {
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("[1,]"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("\"unterminated"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("tru"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{} {}"));
    }
}