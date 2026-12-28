package com.dialogue.service;

import com.dialogue.vo.GraphVO;
import com.dialogue.entity.DialogueChapter;
import com.dialogue.entity.DialogueEdge;
import com.dialogue.entity.DialogueNode;
import com.dialogue.vo.IntegrityReportVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 剧情结构完整性校验服务
 * 基于统一有向图 G=(V,E) 检查章内入口数量及四类拓扑问题：
 * 1. 悬空/无效跳转目标检测 (Broken Target)
 * 2. 无出口死节点检测 (Dead-End Node)
 * 3. 有向环路检测 (Cycle Detection - 三色深度优先搜索 DFS)
 * 4. 不可达孤立节点检测 (Unreachable Orphan Node - 广度优先搜索 BFS)
 */
@Service
@RequiredArgsConstructor
public class IntegrityCheckService {

    private final ChapterGraphService graphs;

    public IntegrityReportVO checkChapter(Long chapterId) {
        return analyze(graphs.load(chapterId));
    }

    public static IntegrityReportVO analyze(GraphVO graph) {
        DialogueChapter chapter = graph.getChapter();
        Long chapterId = chapter.getId();
        List<DialogueNode> nodes = graph.getNodes();
        List<DialogueEdge> edges = graph.getEdges();

        IntegrityReportVO report = new IntegrityReportVO();
        report.setChapterId(chapterId);
        report.setChapterTitle(chapter.getTitle());
        report.setTotalNodes(nodes.size());
        report.setTotalEdges(edges.size());

        Map<Long, DialogueNode> idMap = nodes.stream()
                .collect(Collectors.toMap(DialogueNode::getId, Function.identity()));
        Map<String, DialogueNode> keyMap = nodes.stream()
                .collect(Collectors.toMap(DialogueNode::getNodeKey, Function.identity(), (a, b) -> a));

        // 构建邻接表 (仅收录合法有效目标边)
        Map<Long, List<DialogueEdge>> outEdgesMap = new HashMap<>();
        for (DialogueNode n : nodes) {
            outEdgesMap.put(n.getId(), new ArrayList<>());
        }

        Set<Long> brokenSources = new HashSet<>();
        // 1. 找不到跳转目标的节点/连线检查
        for (DialogueEdge edge : edges) {
            DialogueNode src = idMap.get(edge.getSourceNodeId());
            if (src == null) {
                report.getBrokenTargets().add(new IntegrityReportVO.IssueItem(
                        edge.getSourceNodeId(), "UNKNOWN", "-", "ERROR",
                        "连线 ID=" + edge.getId() + " 的源节点不存在"));
                continue;
            }
            boolean targetValid = edge.getTargetNodeId() != null && idMap.containsKey(edge.getTargetNodeId());
            if (!targetValid) {
                brokenSources.add(src.getId());
                String missingKey = StringUtils.hasText(edge.getTargetNodeKey())
                        ? edge.getTargetNodeKey() : String.valueOf(edge.getTargetNodeId());
                report.getBrokenTargets().add(new IntegrityReportVO.IssueItem(
                        src.getId(), src.getNodeKey(), src.getSpeaker(), "ERROR",
                        "连线选项「" + (StringUtils.hasText(edge.getOptionText()) ? edge.getOptionText() : "默认跳转")
                                + "」指向的目标节点 [" + missingKey + "] 不存在"));
            } else {
                outEdgesMap.get(src.getId()).add(edge);
            }
        }

        // 同时检查节点上声明的 nextNodeKey 是否指向不存在的节点
        for (DialogueNode node : nodes) {
            if (StringUtils.hasText(node.getNextNodeKey()) && !keyMap.containsKey(node.getNextNodeKey())) {
                if (!brokenSources.contains(node.getId())) {
                    report.getBrokenTargets().add(new IntegrityReportVO.IssueItem(
                            node.getId(), node.getNodeKey(), node.getSpeaker(), "ERROR",
                            "节点声明的默认跳转目标 [" + node.getNextNodeKey() + "] 在当前章节中不存在"));
                }
            }
        }

        // 2. 没有出口的死节点检测 (非 END 节点且有效出度为 0)
        for (DialogueNode node : nodes) {
            if (!"END".equalsIgnoreCase(node.getNodeType())) {
                List<DialogueEdge> outs = outEdgesMap.getOrDefault(node.getId(), Collections.emptyList());
                if (outs.isEmpty()) {
                    report.getDeadEndNodes().add(new IntegrityReportVO.IssueItem(
                            node.getId(), node.getNodeKey(), node.getSpeaker(), "ERROR",
                            "非结束节点 [" + node.getNodeKey() + "] 没有任何有效跳转出口，会导致剧情卡死"));
                }
            }
        }

        // 3. 全图迭代 DFS，包括与入口不连通的分量
        detectCycles(nodes, outEdgesMap, idMap, report.getCycles());

        // 4. 不可达孤立节点检测 (从所有 START 节点出发 BFS)
        Set<Long> reachable = new HashSet<>();
        Queue<Long> queue = new LinkedList<>();
        for (DialogueNode node : nodes) {
            if ("START".equalsIgnoreCase(node.getNodeType())) {
                reachable.add(node.getId());
                queue.offer(node.getId());
            }
        }
        if (queue.size() != 1) {
            report.setEntryIssue("章节应有一个 START 节点，当前有 " + queue.size() + " 个");
        }
        while (!queue.isEmpty()) {
            Long curr = queue.poll();
            for (DialogueEdge e : outEdgesMap.getOrDefault(curr, Collections.emptyList())) {
                if (e.getTargetNodeId() != null && reachable.add(e.getTargetNodeId())) {
                    queue.offer(e.getTargetNodeId());
                }
            }
        }
        for (DialogueNode node : nodes) {
            if (!reachable.contains(node.getId())) {
                report.getOrphanNodes().add(new IntegrityReportVO.IssueItem(
                        node.getId(), node.getNodeKey(), node.getSpeaker(), "WARNING",
                        "节点 [" + node.getNodeKey() + "] 无法从任何起始(START)节点到达，属于孤立节点"));
            }
        }

        int errors = (report.getEntryIssue() == null ? 0 : 1) + report.getBrokenTargets().size() + report.getDeadEndNodes().size() + report.getCycles().size();
        int warnings = report.getOrphanNodes().size();
        report.setErrorCount(errors);
        report.setWarningCount(warnings);
        report.setPassed(errors == 0);
        return report;
    }

    private record Frame(Long id, Iterator<DialogueEdge> outgoing) {}

    // active 存放灰色顶点在路径中的下标，finished 为黑色集合。
    private static void detectCycles(List<DialogueNode> nodes, Map<Long, List<DialogueEdge>> adj,
                                     Map<Long, DialogueNode> byId, List<IntegrityReportVO.CycleItem> cycles) {
        Set<Long> finished = new HashSet<>();
        Map<Long, Integer> active = new HashMap<>();
        List<String> path = new ArrayList<>();
        Deque<Frame> stack = new ArrayDeque<>();
        Set<List<String>> reported = new HashSet<>();
        for (DialogueNode root : nodes) {
            if (finished.contains(root.getId())) continue;
            stack.push(new Frame(root.getId(), adj.get(root.getId()).iterator()));
            path.add(root.getNodeKey());
            active.put(root.getId(), 0);
            while (!stack.isEmpty()) {
                Frame frame = stack.peek();
                if (!frame.outgoing().hasNext()) {
                    finished.add(frame.id());
                    active.remove(frame.id());
                    path.remove(path.size() - 1);
                    stack.pop();
                    continue;
                }
                Long v = frame.outgoing().next().getTargetNodeId();
                if (finished.contains(v)) continue;
                if (active.containsKey(v)) {
                    List<String> keys = new ArrayList<>(path.subList(active.get(v), path.size()));
                    keys.add(byId.get(v).getNodeKey());
                    if (reported.add(keys)) {
                        cycles.add(new IntegrityReportVO.CycleItem(keys, "检测到有向环路: " + String.join(" -> ", keys)));
                    }
                } else {
                    active.put(v, path.size());
                    path.add(byId.get(v).getNodeKey());
                    stack.push(new Frame(v, adj.get(v).iterator()));
                }
            }
        }
    }
}
