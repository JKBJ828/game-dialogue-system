package com.dialogue.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ext_chapter_binding")
public class ExtChapterBinding {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chapterId;
    private Long sourceId;
    private String itemKey;
    private String customHeadersJson;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String scriptIndexJson;
    private String lastWritebackStatus;
    private String lastWritebackMessage;
    private LocalDateTime lastWritebackAt;
}
