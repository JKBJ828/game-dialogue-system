package com.dialogue.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("dialogue_chapter")
public class DialogueChapter {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private String chapterCode;
    private String title;
    private String summary;
    private Integer sortOrder;
    private Long entryNodeId;
    private Integer versionNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
