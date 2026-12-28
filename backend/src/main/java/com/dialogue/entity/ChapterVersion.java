package com.dialogue.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.LocalDateTime;

@Data
@TableName("chapter_version")
public class ChapterVersion {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chapterId;
    private Integer versionNo;
    private String versionTag;
    private String commitMessage;
    @JsonIgnore
    private String snapshotJson;
    private Integer nodeCount;
    private Integer edgeCount;
    private String createdBy;
    private LocalDateTime createdAt;
}
