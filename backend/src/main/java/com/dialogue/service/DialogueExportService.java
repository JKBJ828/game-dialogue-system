package com.dialogue.service;

import com.dialogue.vo.GraphVO;
import com.dialogue.entity.DialogueChapter;
import com.dialogue.entity.DialogueEdge;
import com.dialogue.entity.DialogueNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 剧情数据多格式导出服务
 * 将数据库中的节点与边统一转换为程序可直接加载的 JSON / CSV / Lua 结构
 */
@Service
public class DialogueExportService {

    public String export(GraphVO graph, String format) throws Exception {
        DialogueChapter chapter = graph.getChapter();
        List<DialogueNode> nodes = graph.getNodes();
        List<DialogueEdge> edges = graph.getEdges();

        Map<Long, DialogueNode> idMap = nodes.stream()
                .collect(Collectors.toMap(DialogueNode::getId, Function.identity()));
        Map<Long, List<DialogueEdge>> edgesBySource = edges.stream()
                .collect(Collectors.groupingBy(DialogueEdge::getSourceNodeId));

        String fmt = (format == null ? "json" : format.toLowerCase());
        return switch (fmt) {
            case "csv" -> buildCsv(nodes, edgesBySource, idMap);
            case "lua" -> buildLua(chapter, nodes, edgesBySource, idMap);
            case "json" -> buildJson(chapter, nodes, edgesBySource, idMap);
            default -> throw new IllegalArgumentException("仅支持 JSON、CSV 或 Lua 格式");
        };
    }

    private String buildJson(DialogueChapter chapter,
                             List<DialogueNode> nodes,
                             Map<Long, List<DialogueEdge>> edgesBySource,
                             Map<Long, DialogueNode> idMap) throws Exception {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("chapterCode", chapter.getChapterCode());
        root.put("title", chapter.getTitle());
        root.put("version", chapter.getVersionNo());

        List<String> entries = nodes.stream().filter(n -> "START".equals(n.getNodeType()))
                .map(DialogueNode::getNodeKey).toList();
        String entryKey = entries.size() == 1 ? entries.get(0) : "";
        root.put("entryNode", entryKey);

        Map<String, Object> nodeDict = new LinkedHashMap<>();
        for (DialogueNode node : nodes) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", node.getNodeKey());
            item.put("type", node.getNodeType());
            item.put("speaker", node.getSpeaker());
            item.put("emotion", node.getEmotion());
            item.put("text", node.getContent());
            item.put("remark", node.getRemark());

            List<DialogueEdge> outs = edgesBySource.getOrDefault(node.getId(), Collections.emptyList());
            List<Map<String, Object>> options = new ArrayList<>();
            for (DialogueEdge e : outs) {
                Map<String, Object> opt = new LinkedHashMap<>();
                DialogueNode target = e.getTargetNodeId() != null ? idMap.get(e.getTargetNodeId()) : null;
                opt.put("text", e.getOptionText() == null ? "" : e.getOptionText());
                opt.put("condition", e.getConditionExpr() == null ? "" : e.getConditionExpr());
                opt.put("next", target != null ? target.getNodeKey() : e.getTargetNodeKey());
                options.add(opt);
            }
            item.put("options", options);
            nodeDict.put(node.getNodeKey(), item);
        }
        root.put("nodes", nodeDict);

        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper.writeValueAsString(root);
    }

    private String buildCsv(List<DialogueNode> nodes,
                            Map<Long, List<DialogueEdge>> edgesBySource,
                            Map<Long, DialogueNode> idMap) {
        StringBuilder sb = new StringBuilder();
        sb.append("node_key,node_type,speaker,emotion,content,options_and_targets,remark\n");
        for (DialogueNode node : nodes) {
            List<DialogueEdge> outs = edgesBySource.getOrDefault(node.getId(), Collections.emptyList());
            String transitions = outs.stream().map(e -> {
                DialogueNode t = e.getTargetNodeId() != null ? idMap.get(e.getTargetNodeId()) : null;
                String targetKey = t != null ? t.getNodeKey() : String.valueOf(e.getTargetNodeKey());
                String label = (e.getOptionText() == null || e.getOptionText().isEmpty()) ? "NEXT" : e.getOptionText();
                return label + "->" + targetKey;
            }).collect(Collectors.joining(" | "));

            sb.append(csvCell(node.getNodeKey())).append(",")
              .append(csvCell(node.getNodeType())).append(",")
              .append(csvCell(node.getSpeaker())).append(",")
              .append(csvCell(node.getEmotion())).append(",")
              .append(csvCell(node.getContent())).append(",")
              .append(csvCell(transitions)).append(",")
              .append(csvCell(node.getRemark())).append("\n");
        }
        return sb.toString();
    }

    private String buildLua(DialogueChapter chapter,
                            List<DialogueNode> nodes,
                            Map<Long, List<DialogueEdge>> edgesBySource,
                            Map<Long, DialogueNode> idMap) {
        StringBuilder sb = new StringBuilder();
        sb.append("-- Auto-generated by Game Dialogue Management System\n");
        sb.append("-- Chapter: ").append(escapeLua(chapter.getChapterCode())).append(" ").append(escapeLua(chapter.getTitle())).append("\n");
        sb.append("return {\n");
        sb.append("    chapterCode = \"").append(escapeLua(chapter.getChapterCode())).append("\",\n");
        sb.append("    nodes = {\n");
        for (DialogueNode node : nodes) {
            sb.append("        [\"").append(escapeLua(node.getNodeKey())).append("\"] = {\n");
            sb.append("            type = \"").append(escapeLua(node.getNodeType())).append("\",\n");
            sb.append("            speaker = \"").append(escapeLua(node.getSpeaker())).append("\",\n");
            sb.append("            emotion = \"").append(escapeLua(node.getEmotion())).append("\",\n");
            sb.append("            text = \"").append(escapeLua(node.getContent())).append("\",\n");
            sb.append("            options = {\n");
            for (DialogueEdge e : edgesBySource.getOrDefault(node.getId(), Collections.emptyList())) {
                DialogueNode t = e.getTargetNodeId() != null ? idMap.get(e.getTargetNodeId()) : null;
                String targetKey = t != null ? t.getNodeKey() : String.valueOf(e.getTargetNodeKey());
                sb.append("                { text = \"").append(escapeLua(e.getOptionText()))
                  .append("\", condition = \"").append(escapeLua(e.getConditionExpr()))
                  .append("\", next = \"").append(escapeLua(targetKey)).append("\" },\n");
            }
            sb.append("            }\n");
            sb.append("        },\n");
        }
        sb.append("    }\n}\n");
        return sb.toString();
    }

    private String csvCell(String val) {
        if (val == null) return "\"\"";
        return "\"" + val.replace("\"", "\"\"").replace("\n", " ") + "\"";
    }

    private String escapeLua(String val) {
        if (val == null) return "";
        return val.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
    }
}
