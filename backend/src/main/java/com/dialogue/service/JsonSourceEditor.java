package com.dialogue.service;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * 按原文件的字符偏移替换变动的 JSON 值。保留未编辑的缩进、转义、混排行和行尾。
 * 数组长度或对象键集合变化时，只重新序列化发生结构变化的容器。
 */
final class JsonSourceEditor {
    private final ObjectMapper mapper;
    private final String source;
    private final StringBuilder result = new StringBuilder();
    private int copied;

    private JsonSourceEditor(ObjectMapper mapper, String source) {
        this.mapper = mapper;
        this.source = source;
    }

    static String render(ObjectMapper mapper, String source, JsonNode before, JsonNode after) throws IOException {
        if (before.equals(after)) return source;
        JsonSourceEditor editor = new JsonSourceEditor(mapper, source);
        try (JsonParser parser = mapper.getFactory().createParser(source)) {
            parser.nextToken();
            editor.patch(parser, before, after);
            if (parser.nextToken() != null) throw new IOException("JSON 末尾有额外数据");
        }
        String output = editor.result.append(source, editor.copied, source.length()).toString();
        if (!after.equals(mapper.readTree(output))) throw new IOException("写回内容校验失败");
        return output;
    }

    private void patch(JsonParser parser, JsonNode before, JsonNode after) throws IOException {
        if (before.equals(after)) {
            parser.skipChildren();
            return;
        }
        if (before.isArray() && after.isArray() && before.size() == after.size()) {
            int i = 0;
            while (parser.nextToken() != JsonToken.END_ARRAY) {
                patch(parser, before.get(i), after.get(i));
                i++;
            }
        } else if (before.isObject() && after.isObject() && sameKeys(before, after)) {
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String key = parser.currentName();
                parser.nextToken();
                patch(parser, before.get(key), after.get(key));
            }
        } else {
            int start = Math.toIntExact(parser.getTokenLocation().getCharOffset());
            parser.skipChildren();
            parser.finishToken();
            int end = Math.toIntExact(parser.getCurrentLocation().getCharOffset());
            result.append(source, copied, start).append(mapper.writer()
                    .without(com.fasterxml.jackson.databind.SerializationFeature.INDENT_OUTPUT)
                    .writeValueAsString(after));
            copied = end;
        }
    }

    private boolean sameKeys(JsonNode a, JsonNode b) {
        if (a.size() != b.size()) return false;
        var names = a.fieldNames();
        while (names.hasNext()) if (!b.has(names.next())) return false;
        return true;
    }
}
