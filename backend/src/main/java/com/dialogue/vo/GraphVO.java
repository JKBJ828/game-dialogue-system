package com.dialogue.vo;

import com.dialogue.entity.DialogueChapter;
import com.dialogue.entity.DialogueEdge;
import com.dialogue.entity.DialogueNode;
import lombok.Data;

import java.util.List;

/**
 * 章节对话图视图对象 (统一顶点与边集合)
 */
@Data
public class GraphVO {
    private DialogueChapter chapter;
    private List<DialogueNode> nodes;
    private List<DialogueEdge> edges;
}
