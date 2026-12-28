package com.dialogue.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 对话分支连线实体 (统一有向图模型中的有向边 E)
 */
@Data
@TableName("dialogue_edge")
public class DialogueEdge {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chapterId;
    private Long sourceNodeId;
    private Long targetNodeId;
    private String targetNodeKey;
    private String optionText;
    private String conditionExpr;
    private Integer sortOrder;
    private LocalDateTime createdAt;
}
