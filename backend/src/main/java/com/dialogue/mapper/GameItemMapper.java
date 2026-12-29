package com.dialogue.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dialogue.entity.GameItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface GameItemMapper extends BaseMapper<GameItem> {

    @Select("""
            SELECT id, project_id, item_code, name, aliases, category, sub_category,
                   description, flavor_text, shop_flavor_text, note_tags, price_gold,
                   stats_summary, icon_path, illustration_path, icon_version,
                   source_file, shop_source_file, source_meta_json, auto_writeback,
                   last_sync_status, last_sync_message, sort_order, created_at, updated_at
            FROM game_item
            WHERE project_id = #{projectId}
            ORDER BY sort_order ASC, id ASC
            """)
    List<GameItem> listWithoutBlob(@Param("projectId") Long projectId);

    @Select("SELECT id FROM game_item WHERE project_id = #{projectId} ORDER BY sort_order ASC, id ASC")
    List<Long> orderedIds(@Param("projectId") Long projectId);

    @Update("UPDATE game_item SET sort_order = #{sortOrder} WHERE id = #{id} AND project_id = #{projectId}")
    int updateSortOrder(@Param("projectId") Long projectId, @Param("id") Long id, @Param("sortOrder") int sortOrder);
}
