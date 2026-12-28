package com.dialogue.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dialogue.entity.DialogueEdge;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DialogueEdgeMapper extends BaseMapper<DialogueEdge> {
    @Select("""
        SELECT COALESCE(MAX(sort_order), 0) + 1 FROM dialogue_edge
        WHERE chapter_id = #{chapter} AND source_node_id = #{source}
        """)
    int nextOrder(@Param("chapter") Long chapter, @Param("source") Long source);
}
