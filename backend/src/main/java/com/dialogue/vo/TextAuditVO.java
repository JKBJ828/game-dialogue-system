package com.dialogue.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 台词字数统计、敏感词检查与术语一致性审核报告
 */
@Data
public class TextAuditVO {
    private Long chapterId;
    private int totalNodes;
    private int totalChars;
    private int maxSingleNodeChars;
    private int overLimitCount;
    private int charLimit;
    private Map<String, Integer> speakerWordCounts = new LinkedHashMap<>();
    private List<SensitiveHit> sensitiveHits = new ArrayList<>();
    private List<GlossaryWarning> glossaryWarnings = new ArrayList<>();
    private List<OverLimitItem> overLimitNodes = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SensitiveHit {
        private Long nodeId;
        private String nodeKey;
        private String speaker;
        private String word;
        private String level;
        private String replacement;
        private String snippet;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GlossaryWarning {
        private Long nodeId;
        private String nodeKey;
        private String usedAlias;
        private String standardTerm;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OverLimitItem {
        private Long nodeId;
        private String nodeKey;
        private String speaker;
        private int charCount;
    }
}
