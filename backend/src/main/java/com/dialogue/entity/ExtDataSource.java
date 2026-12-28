package com.dialogue.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ext_data_source")
public class ExtDataSource {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private String categoryName;
    private String filePath;
    private String presetType;
    private String fieldMappingJson;
    private Integer autoWriteback;
    private Integer backupCreated;
    private LocalDateTime lastSyncAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
