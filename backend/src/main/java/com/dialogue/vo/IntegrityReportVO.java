package com.dialogue.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 剧情结构完整性检查报告
 */
@Data
public class IntegrityReportVO {
    private Long chapterId;
    private String chapterTitle;
    private boolean passed;
    private String entryIssue;
    private int totalNodes;
    private int totalEdges;
    private int errorCount;
    private int warningCount;
    private List<IssueItem> brokenTargets = new ArrayList<>();
    private List<IssueItem> deadEndNodes = new ArrayList<>();
    private List<CycleItem> cycles = new ArrayList<>();
    private List<IssueItem> orphanNodes = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class IssueItem {
        private Long nodeId;
        private String nodeKey;
        private String speaker;
        private String severity; // ERROR / WARNING
        private String message;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CycleItem {
        private List<String> pathKeys;
        private String description;
    }
}
