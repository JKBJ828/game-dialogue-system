package com.dialogue.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import com.baomidou.mybatisplus.annotation.TableField;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDateTime;

@Data
@TableName("game_character")
public class GameCharacter {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private String charCode;
    private String name;
    private String roleType;
    private String avatarColor;
    private String personality;
    private String description;
    private Integer portrait;
    private String keywords;
    private String relationships;
    private String sampleDialogue;
    // 列表只返回版本号。图片原始字节由专用查询按需加载。
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String avatarVersion;
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String spriteVersion;
    @TableField(exist = false)
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String avatarUpload;
    @TableField(exist = false)
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String spriteUpload;
    private LocalDateTime createdAt;
}
