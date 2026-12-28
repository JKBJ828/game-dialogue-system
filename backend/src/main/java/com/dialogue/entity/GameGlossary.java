package com.dialogue.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("game_glossary")
public class GameGlossary {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private String term;
    private String aliases;
    private String category;
    private String definition;
    private LocalDateTime createdAt;
}
