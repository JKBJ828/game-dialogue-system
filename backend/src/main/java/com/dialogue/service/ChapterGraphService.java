package com.dialogue.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dialogue.entity.*;
import com.dialogue.mapper.*;
import com.dialogue.vo.GraphVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 画布、校验、快照和导出共用的读取顺序和章节边界。 */
@Service
@RequiredArgsConstructor
public class ChapterGraphService {
    private final DialogueChapterMapper chapters;
    private final DialogueNodeMapper nodes;
    private final DialogueEdgeMapper edges;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GraphVO load(Long id) {
        DialogueChapter chapter = chapters.selectById(id);
        if (chapter == null) throw new IllegalArgumentException("章节不存在");
        GraphVO graph = new GraphVO();
        graph.setChapter(chapter);
        graph.setNodes(listNodes(id));
        graph.setEdges(edges.selectList(new LambdaQueryWrapper<DialogueEdge>()
                .eq(DialogueEdge::getChapterId, id)
                .orderByAsc(DialogueEdge::getSortOrder, DialogueEdge::getId)));
        return graph;
    }

    public List<DialogueNode> listNodes(Long id) {
        return nodes.selectList(new LambdaQueryWrapper<DialogueNode>()
                .eq(DialogueNode::getChapterId, id).orderByAsc(DialogueNode::getNodeKey));
    }
}
