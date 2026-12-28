package com.dialogue.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.dialogue.entity.ChapterVersion;
import com.dialogue.entity.DialogueChapter;
import com.dialogue.entity.DialogueEdge;
import com.dialogue.entity.DialogueNode;
import com.dialogue.mapper.ChapterVersionMapper;
import com.dialogue.mapper.DialogueChapterMapper;
import com.dialogue.mapper.DialogueEdgeMapper;
import com.dialogue.mapper.DialogueNodeMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 章节版本快照记录与回滚服务
 */
@Service
@RequiredArgsConstructor
public class ChapterVersionService {

    private final DialogueChapterMapper chapterMapper;
    private final DialogueNodeMapper nodeMapper;
    private final DialogueEdgeMapper edgeMapper;
    private final ChapterVersionMapper versionMapper;

    private final ChapterGraphService graphs;

    private ObjectMapper createMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        return mapper;
    }

    @Data
    public static class SnapshotPayload {
        private List<DialogueNode> nodes;
        private List<DialogueEdge> edges;
    }

    public List<ChapterVersion> listVersions(Long chapterId) {
        return versionMapper.selectList(
                new LambdaQueryWrapper<ChapterVersion>()
                        .eq(ChapterVersion::getChapterId, chapterId)
                        .select(ChapterVersion.class, field -> !"snapshotJson".equals(field.getProperty()))
                        .orderByDesc(ChapterVersion::getVersionNo));
    }

    @Transactional(rollbackFor = Exception.class)
    public ChapterVersion createSnapshot(Long chapterId, String versionTag, String commitMessage, String operator) throws Exception {
        DialogueChapter chapter = chapterMapper.lockById(chapterId);
        if (chapter == null) throw new IllegalArgumentException("章节不存在");
        var graph = graphs.load(chapterId);
        List<DialogueNode> nodes = graph.getNodes();
        List<DialogueEdge> edges = graph.getEdges();

        SnapshotPayload payload = new SnapshotPayload();
        payload.setNodes(nodes);
        payload.setEdges(edges);

        int nextVer = (chapter.getVersionNo() == null ? 0 : chapter.getVersionNo()) + 1;
        chapter.setVersionNo(nextVer);
        chapterMapper.updateById(chapter);

        ChapterVersion ver = new ChapterVersion();
        ver.setChapterId(chapterId);
        ver.setVersionNo(nextVer);
        ver.setVersionTag(versionTag == null || versionTag.isBlank() ? "v" + nextVer + ".0" : versionTag);
        ver.setCommitMessage(commitMessage);
        ver.setSnapshotJson(createMapper().writeValueAsString(payload));
        ver.setNodeCount(nodes.size());
        ver.setEdgeCount(edges.size());
        ver.setCreatedBy(operator == null ? "主策划" : operator);
        versionMapper.insert(ver);
        return ver;
    }

    @Transactional(rollbackFor = Exception.class)
    public void rollbackToVersion(Long chapterId, Long versionId) throws Exception {
        if (chapterMapper.lockById(chapterId) == null) throw new IllegalArgumentException("章节不存在");
        ChapterVersion ver = versionMapper.selectById(versionId);
        if (ver == null || !ver.getChapterId().equals(chapterId)) {
            throw new IllegalArgumentException("版本记录不存在");
        }
        SnapshotPayload payload = createMapper().readValue(ver.getSnapshotJson(), SnapshotPayload.class);

        // 清空当前章节节点与连线
        edgeMapper.delete(new LambdaQueryWrapper<DialogueEdge>().eq(DialogueEdge::getChapterId, chapterId));
        nodeMapper.delete(new LambdaQueryWrapper<DialogueNode>().eq(DialogueNode::getChapterId, chapterId));

        // 重建节点并维护旧ID->新ID映射，保证连线引用完整
        Map<Long, Long> oldToNewId = new HashMap<>();
        for (DialogueNode oldNode : payload.getNodes()) {
            Long oldId = oldNode.getId();
            oldNode.setId(null);
            oldNode.setChapterId(chapterId);
            nodeMapper.insert(oldNode);
            oldToNewId.put(oldId, oldNode.getId());
        }
        List<DialogueNode> starts = payload.getNodes().stream()
                .filter(n -> "START".equals(n.getNodeType())).toList();
        chapterMapper.update(null, new LambdaUpdateWrapper<DialogueChapter>()
                .eq(DialogueChapter::getId, chapterId)
                .set(DialogueChapter::getEntryNodeId, starts.size() == 1 ? starts.get(0).getId() : null));
        for (DialogueEdge oldEdge : payload.getEdges()) {
            oldEdge.setId(null);
            oldEdge.setChapterId(chapterId);
            oldEdge.setSourceNodeId(oldToNewId.get(oldEdge.getSourceNodeId()));
            if (oldEdge.getTargetNodeId() != null) {
                oldEdge.setTargetNodeId(oldToNewId.get(oldEdge.getTargetNodeId()));
            }
            if (oldEdge.getSourceNodeId() == null) {
                throw new IllegalArgumentException("快照包含无效源节点，已取消恢复");
            }
            edgeMapper.insert(oldEdge);
        }
    }
}
