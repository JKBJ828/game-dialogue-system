package com.dialogue;

import com.dialogue.entity.DialogueChapter;
import com.dialogue.entity.DialogueEdge;
import com.dialogue.entity.DialogueNode;
import com.dialogue.mapper.DialogueChapterMapper;
import com.dialogue.mapper.DialogueEdgeMapper;
import com.dialogue.mapper.DialogueNodeMapper;
import com.dialogue.service.IntegrityCheckService;
import com.dialogue.service.ChapterGraphService;
import com.dialogue.vo.IntegrityReportVO;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 剧情图完整性检查算法单元测试
 */
class IntegrityCheckServiceTest {

    @Test
    void testIntegrityCheckDetectsCycleDeadEndBrokenTargetAndOrphan() {
        DialogueChapterMapper chapterMapper = Mockito.mock(DialogueChapterMapper.class);
        DialogueNodeMapper nodeMapper = Mockito.mock(DialogueNodeMapper.class);
        DialogueEdgeMapper edgeMapper = Mockito.mock(DialogueEdgeMapper.class);

        DialogueChapter ch = new DialogueChapter();
        ch.setId(2L);
        ch.setTitle("测试章节");

        DialogueNode n1 = node(10L, "C2_001", "START", "林夜", "开场");
        DialogueNode n2 = node(11L, "C2_002", "BRANCH", "莉拉", "分支");
        DialogueNode n3 = node(12L, "C2_003", "DIALOGUE", "林夜", "回环");
        DialogueNode n4 = node(13L, "C2_004", "DIALOGUE", "莉拉", "死节点");
        DialogueNode n5 = node(14L, "C2_005", "DIALOGUE", "旁白", "孤立且断链");

        DialogueEdge e1 = edge(10L, 10L, 11L, "C2_002", "");
        DialogueEdge e2 = edge(11L, 11L, 12L, "C2_003", "左路");
        DialogueEdge e3 = edge(12L, 12L, 11L, "C2_002", "折返");
        DialogueEdge e4 = edge(13L, 11L, 13L, "C2_004", "右路");
        DialogueEdge e5 = edge(14L, 14L, null, "C2_999", "悬空目标");

        when(chapterMapper.selectById(2L)).thenReturn(ch);
        when(nodeMapper.selectList(any())).thenReturn(List.of(n1, n2, n3, n4, n5));
        when(edgeMapper.selectList(any())).thenReturn(List.of(e1, e2, e3, e4, e5));

        IntegrityCheckService service = new IntegrityCheckService(new ChapterGraphService(chapterMapper, nodeMapper, edgeMapper));
        IntegrityReportVO report = service.checkChapter(2L);

        assertFalse(report.isPassed());
        assertEquals(1, report.getBrokenTargets().size());
        assertEquals(2, report.getDeadEndNodes().size()); // C2_004 和 C2_005(有效出度为0)
        assertEquals(1, report.getCycles().size());
        assertEquals(1, report.getOrphanNodes().size());
    }

    @Test
    void deepChainAndSelfLoop() {
        var g = new com.dialogue.vo.GraphVO();
        g.setChapter(new DialogueChapter());
        g.setNodes(new java.util.ArrayList<>());
        g.setEdges(new java.util.ArrayList<>());
        long size = 20000;
        for (long i = 1; i <= size; i++) {
            g.getNodes().add(node(i, "N" + i, i == 1 ? "START" : i == size ? "END" : "DIALOGUE", "", ""));
            if (i > 1) g.getEdges().add(edge(i - 1, i - 1, i, "N" + i, ""));
        }
        assertTrue(IntegrityCheckService.analyze(g).isPassed());
        g.getEdges().add(edge(size, 10L, 10L, "N10", ""));
        assertEquals(List.of("N10", "N10"), IntegrityCheckService.analyze(g).getCycles().get(0).getPathKeys());
    }

    private DialogueNode node(Long id, String key, String type, String speaker, String content) {
        DialogueNode n = new DialogueNode();
        n.setId(id);
        n.setChapterId(2L);
        n.setNodeKey(key);
        n.setNodeType(type);
        n.setSpeaker(speaker);
        n.setContent(content);
        return n;
    }

    private DialogueEdge edge(Long id, Long src, Long tgt, String tgtKey, String opt) {
        DialogueEdge e = new DialogueEdge();
        e.setId(id);
        e.setChapterId(2L);
        e.setSourceNodeId(src);
        e.setTargetNodeId(tgt);
        e.setTargetNodeKey(tgtKey);
        e.setOptionText(opt);
        return e;
    }
}
