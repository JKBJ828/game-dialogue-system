package com.dialogue.service;

import com.dialogue.entity.DialogueEdge;
import com.dialogue.entity.DialogueNode;
import com.dialogue.vo.GraphVO;

import java.util.*;

/**
 * 游戏普通步骤只能顺序执行。每个选项可以内嵌一句回复，再用 next_step 跳转。
 * 先把必须相邻的普通步骤串起来，再对选项目标编号，不按第一条路线猜汇合点。
 */
final class TowerPlan {
    static final class Draft extends RuntimeException {
        Draft(String reason) { super(reason); }
    }

    record Choice(DialogueEdge edge, DialogueNode reply, Long destination) {}
    record Step(DialogueNode node, List<Choice> choices) {}

    final List<Step> steps = new ArrayList<>();
    final Map<Long, Integer> positions = new HashMap<>();

    static boolean hasChoices(GraphVO graph) {
        Set<Long> seen = new HashSet<>();
        for (DialogueEdge e : graph.getEdges()) {
            if (!seen.add(e.getSourceNodeId()) || labelled(e)) return true;
        }
        return false;
    }

    private static boolean labelled(DialogueEdge e) {
        return e.getOptionText() != null && !e.getOptionText().isBlank();
    }

    TowerPlan(GraphVO graph, Set<Long> originalSteps) {
        Map<Long, DialogueNode> nodes = new LinkedHashMap<>();
        Map<Long, List<DialogueEdge>> outgoing = new HashMap<>();
        Map<Long, Integer> incoming = new HashMap<>();
        Long start = null;
        for (DialogueNode n : graph.getNodes()) {
            nodes.put(n.getId(), n);
            outgoing.put(n.getId(), new ArrayList<>());
            if ("START".equals(n.getNodeType())) start = n.getId();
        }
        for (DialogueEdge e : graph.getEdges()) {
            outgoing.get(e.getSourceNodeId()).add(e);
            incoming.merge(e.getTargetNodeId(), 1, Integer::sum);
        }
        Set<Long> branches = new HashSet<>();
        for (var entry : outgoing.entrySet()) {
            List<DialogueEdge> edges = entry.getValue();
            if (edges.size() > 1 || edges.stream().anyMatch(TowerPlan::labelled)) {
                if (!edges.stream().allMatch(TowerPlan::labelled)) throw new Draft("同一分支的每个选项都需要文字");
                branches.add(entry.getKey());
            }
        }

        Map<Long, List<Choice>> choices = new HashMap<>();
        Set<Long> replies = new HashSet<>();
        for (Long id : branches) {
            List<Choice> group = new ArrayList<>();
            for (DialogueEdge edge : outgoing.get(id)) {
                Long target = edge.getTargetNodeId();
                DialogueNode reply = null;
                // 汇合节点或另一个分支必须是独立步骤，不能被某一个选项吞掉。
                if (incoming.get(target) == 1 && !branches.contains(target) && !originalSteps.contains(target)) {
                    replies.add(target);
                    reply = nodes.get(target);
                    List<DialogueEdge> next = outgoing.get(target);
                    target = next.isEmpty() ? null : next.get(0).getTargetNodeId();
                }
                group.add(new Choice(edge, reply, target));
            }
            choices.put(id, group);
        }

        Map<Long, Long> follow = new HashMap<>();
        Set<Long> forced = new HashSet<>();
        Long terminal = null;
        for (Long id : nodes.keySet()) {
            if (replies.contains(id)) continue;
            if (branches.contains(id)) {
                List<Choice> group = choices.get(id);
                long ends = group.stream().filter(c -> c.destination() == null).count();
                if (ends == 0) continue;
                if (ends != group.size()) throw new Draft("同一组选项不能部分结束、部分继续，请设置共同结束步骤");
            } else if (!outgoing.get(id).isEmpty()) {
                Long next = outgoing.get(id).get(0).getTargetNodeId();
                if ("choice_reply".equals(nodes.get(next).getRemark())) throw new Draft("回复节点缺少选项文字");
                if (!forced.add(next)) throw new Draft("多个普通步骤无法同时顺序进入同一节点，请在选项回复后汇合");
                follow.put(id, next);
                continue;
            }
            if (terminal != null) throw new Draft("游戏脚本不能表达多个独立终点，请让路线汇合或在同一组选项结束");
            terminal = id;
        }

        List<Long> heads = new ArrayList<>();
        heads.add(start);
        for (Long id : nodes.keySet()) {
            if (!id.equals(start) && !replies.contains(id) && !forced.contains(id)) heads.add(id);
        }
        List<Step> last = null;
        for (Long head : heads) {
            List<Step> chain = new ArrayList<>();
            for (Long id = head; id != null; id = follow.get(id)) {
                chain.add(new Step(nodes.get(id), choices.getOrDefault(id, List.of())));
            }
            if (chain.get(chain.size()-1).node().getId().equals(terminal)) last = chain;
            else steps.addAll(chain);
        }
        if (last == null) throw new Draft("脚本没有可执行的结束步骤");
        steps.addAll(last);
        if (!steps.get(0).node().getId().equals(start) || steps.size()+replies.size()!=nodes.size())
            throw new Draft("脚本顺序无法覆盖全部节点");
        for (int i=0; i<steps.size(); i++) positions.put(steps.get(i).node().getId(), i);
    }
}
