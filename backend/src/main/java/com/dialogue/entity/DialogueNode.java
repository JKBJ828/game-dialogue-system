package com.dialogue.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 对话节点实体 (统一有向图模型中的顶点 V)
 */
@Data
@TableName("dialogue_node")
public class DialogueNode {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chapterId;
    private String nodeKey;
    /** START / DIALOGUE / BRANCH / END */
    private String nodeType;
    private Long characterId;
    private String speaker;
    private String emotion;
    private String content;
    private String nextNodeKey;
    private Double posX;
    private Double posY;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
