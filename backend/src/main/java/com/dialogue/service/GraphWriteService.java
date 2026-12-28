package com.dialogue.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.dialogue.entity.*;
import com.dialogue.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.util.List;
import java.util.Set;

/** 先取得章节锁再校验并写入，避免编辑与整章恢复交错。 */
@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class GraphWriteService {
    private final DialogueNodeMapper nodes;
    private final DialogueEdgeMapper edges;
    private final DialogueChapterMapper chapters;
    private final ChapterVersionMapper versions;
    private final ExtChapterBindingMapper bindings;

    private void lock(Long id) {
        Assert.isTrue(id != null && chapters.lockById(id) != null, "章节不存在");
    }

    private DialogueNode requireNode(Long id, Long chapterId) {
        DialogueNode node = id == null ? null : nodes.selectById(id);
        Assert.isTrue(node != null && chapterId.equals(node.getChapterId()), "节点不存在或不属于本章");
        return node;
    }

    private DialogueNode lockNode(Long id) {
        DialogueNode n = nodes.selectById(id);
        Assert.notNull(n, "节点不存在");
        lock(n.getChapterId());
        return requireNode(id, n.getChapterId());
    }

    private void validate(DialogueNode n) {
        Assert.hasText(n.getNodeKey(), "节点编码不能为空");
        n.setNodeKey(n.getNodeKey().trim());
        Assert.isTrue(n.getNodeKey().length() <= 64, "节点编码过长");
        Assert.isTrue(Set.of("START", "DIALOGUE", "BRANCH", "END").contains(n.getNodeType()), "无效节点类型");
    }

    public DialogueNode createNode(DialogueNode n) {
        lock(n.getChapterId());
        n.setId(null);
        n.setNextNodeKey(null);
        if (n.getNodeType() == null) n.setNodeType("DIALOGUE");
        if (n.getEmotion() == null) n.setEmotion("normal");
        if (n.getPosX() == null) n.setPosX(200.0);
        if (n.getPosY() == null) n.setPosY(200.0);
        Assert.notNull(n.getContent(), "缺少台词字段");
        validate(n);
        nodes.insert(n);
        if ("START".equals(n.getNodeType())) refreshEntry(n.getChapterId());
        return n;
    }

    public DialogueNode updateNode(Long id, DialogueNode patch) {
        DialogueNode old = lockNode(id);
        Long chapter = old.getChapterId();
        Assert.isTrue(patch.getChapterId() == null || chapter.equals(patch.getChapterId()), "不能跨章移动节点");
        patch.setId(id);
        patch.setNextNodeKey(null); // 由连线推导，忽略客户端缓存
        if (patch.getNodeKey() == null) patch.setNodeKey(old.getNodeKey());
        if (patch.getNodeType() == null) patch.setNodeType(old.getNodeType());
        validate(patch);
        nodes.updateById(patch);
        if (!old.getNodeKey().equals(patch.getNodeKey())) {
            edges.update(null, new LambdaUpdateWrapper<DialogueEdge>()
                    .eq(DialogueEdge::getChapterId, chapter).eq(DialogueEdge::getTargetNodeId, id)
                    .set(DialogueEdge::getTargetNodeKey, patch.getNodeKey()));
            nodes.update(null, new LambdaUpdateWrapper<DialogueNode>()
                    .eq(DialogueNode::getChapterId, chapter).eq(DialogueNode::getNextNodeKey, old.getNodeKey())
                    .set(DialogueNode::getNextNodeKey, patch.getNodeKey()));
        }
        if (!old.getNodeType().equals(patch.getNodeType())) refreshEntry(chapter);
        return nodes.selectById(id);
    }

    public record Position(Long id, Double posX, Double posY) {}

    private void setPosition(Long chapter, Position p) {
        Assert.isTrue(p != null && p.id() != null && p.posX() != null && p.posY() != null
                && Double.isFinite(p.posX()) && Double.isFinite(p.posY()), "缺少节点或坐标无效");
        int rows = nodes.update(null, new LambdaUpdateWrapper<DialogueNode>()
                .eq(DialogueNode::getId, p.id()).eq(DialogueNode::getChapterId, chapter)
                .set(DialogueNode::getPosX, p.posX()).set(DialogueNode::getPosY, p.posY()));
        Assert.isTrue(rows == 1, "排版包含失效或跨章节点");
    }

    public void move(Long id, Double x, Double y) {
        DialogueNode n = lockNode(id);
        setPosition(n.getChapterId(), new Position(id, x == null ? n.getPosX() : x, y == null ? n.getPosY() : y));
    }

    public void layout(Long chapter, List<Position> positions) {
        lock(chapter);
        for (Position p : positions) setPosition(chapter, p);
    }

    public void deleteNode(Long id) {
        DialogueNode n = lockNode(id);
        Long chapter = n.getChapterId();
        List<Long> parents = edges.selectList(new LambdaQueryWrapper<DialogueEdge>()
                .eq(DialogueEdge::getChapterId, chapter).eq(DialogueEdge::getTargetNodeId, id))
                .stream().map(DialogueEdge::getSourceNodeId).distinct().toList();
        edges.delete(new LambdaQueryWrapper<DialogueEdge>().eq(DialogueEdge::getChapterId, chapter)
                .and(q -> q.eq(DialogueEdge::getSourceNodeId, id).or().eq(DialogueEdge::getTargetNodeId, id)));
        nodes.deleteById(id);
        parents.forEach(parent -> refreshNext(chapter, parent));
        if ("START".equals(n.getNodeType())) refreshEntry(chapter);
    }

    private void refreshEntry(Long chapter) {
        List<DialogueNode> starts = nodes.selectList(new LambdaQueryWrapper<DialogueNode>()
                .eq(DialogueNode::getChapterId, chapter).eq(DialogueNode::getNodeType, "START"));
        chapters.update(null, new LambdaUpdateWrapper<DialogueChapter>().eq(DialogueChapter::getId, chapter)
                .set(DialogueChapter::getEntryNodeId, starts.size() == 1 ? starts.get(0).getId() : null));
    }

    private void refreshNext(Long chapter, Long src) {
        List<DialogueEdge> out = edges.selectList(new LambdaQueryWrapper<DialogueEdge>()
                .eq(DialogueEdge::getChapterId, chapter).eq(DialogueEdge::getSourceNodeId, src));
        nodes.update(null, new LambdaUpdateWrapper<DialogueNode>()
                .eq(DialogueNode::getChapterId, chapter).eq(DialogueNode::getId, src)
                .set(DialogueNode::getNextNodeKey, out.size() == 1 ? out.get(0).getTargetNodeKey() : null));
    }

    private DialogueEdge lockEdge(Long id) {
        DialogueEdge old = edges.selectById(id);
        Assert.notNull(old, "连线不存在");
        lock(old.getChapterId());
        DialogueEdge current = edges.selectById(id);
        Assert.notNull(current, "连线已失效");
        return current;
    }

    public DialogueEdge saveEdge(Long id, DialogueEdge e) {
        if (id == null) {
            lock(e.getChapterId());
        } else {
            DialogueEdge old = lockEdge(id);
            Assert.isTrue(e.getChapterId() == null || old.getChapterId().equals(e.getChapterId()), "不能跨章移动连线");
            Assert.isTrue(e.getSourceNodeId() == null || old.getSourceNodeId().equals(e.getSourceNodeId()), "不能更改连线源节点");
            e.setChapterId(old.getChapterId());
            e.setSourceNodeId(old.getSourceNodeId());
            if (e.getTargetNodeId() == null) e.setTargetNodeId(old.getTargetNodeId());
        }
        e.setId(id);
        requireNode(e.getSourceNodeId(), e.getChapterId());
        e.setTargetNodeKey(requireNode(e.getTargetNodeId(), e.getChapterId()).getNodeKey());
        String normalizedOption = e.getOptionText() == null ? "" : e.getOptionText().trim();
        List<DialogueEdge> samePair = edges.selectList(new LambdaQueryWrapper<DialogueEdge>()
                .eq(DialogueEdge::getChapterId, e.getChapterId())
                .eq(DialogueEdge::getSourceNodeId, e.getSourceNodeId())
                .eq(DialogueEdge::getTargetNodeId, e.getTargetNodeId()));
        boolean duplicate = samePair.stream().anyMatch(existing ->
                !existing.getId().equals(id)
                        && (existing.getOptionText() == null ? "" : existing.getOptionText().trim()).equals(normalizedOption));
        Assert.isTrue(!duplicate, "该连线已存在，无需重复创建");
        if (id == null) {
            if (e.getSortOrder() == null) e.setSortOrder(edges.nextOrder(e.getChapterId(), e.getSourceNodeId()));
            edges.insert(e);
        } else {
            edges.updateById(e);
        }
        refreshNext(e.getChapterId(), e.getSourceNodeId());
        return edges.selectById(e.getId());
    }

    public void deleteEdge(Long id) {
        DialogueEdge e = lockEdge(id);
        edges.deleteById(id);
        refreshNext(e.getChapterId(), e.getSourceNodeId());
    }

    public void deleteChapter(Long id) {
        lock(id);
        bindings.delete(new LambdaQueryWrapper<ExtChapterBinding>().eq(ExtChapterBinding::getChapterId, id));
        versions.delete(new LambdaQueryWrapper<ChapterVersion>().eq(ChapterVersion::getChapterId, id));
        edges.delete(new LambdaQueryWrapper<DialogueEdge>().eq(DialogueEdge::getChapterId, id));
        nodes.delete(new LambdaQueryWrapper<DialogueNode>().eq(DialogueNode::getChapterId, id));
        chapters.deleteById(id);
    }
}
