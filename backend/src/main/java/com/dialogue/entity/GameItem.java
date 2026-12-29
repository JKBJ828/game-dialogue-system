package com.dialogue.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("game_item")
public class GameItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private String itemCode;
    private String name;
    private String aliases;
    private String category;
    private String subCategory;
    private String description;
    private String flavorText;
    private String shopFlavorText;
    private String noteTags;
    private Integer priceGold;
    private String statsSummary;
    private String iconPath;
    private String illustrationPath;
    private String iconVersion;
    @JsonIgnore
    private byte[] iconImage;
    private String sourceFile;
    private String shopSourceFile;
    private String sourceMetaJson;
    private Integer autoWriteback;
    private String lastSyncStatus;
    private String lastSyncMessage;
    private Integer sortOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 前端上传自定义图标 dataURL，或者是 "__CLEAR__" 清除上传图标 */
    @TableField(exist = false)
    private String iconUpload;

    /** 新建道具时是否同时追加写入绑定的外部 JSON 文件 */
    @TableField(exist = false)
    private Boolean appendToSource;

    @TableField(exist = false)
    private Boolean hasCustomIcon;

    @TableField(exist = false)
    private Boolean hasFileIcon;

    @TableField(exist = false)
    private Boolean hasIllustration;
}
