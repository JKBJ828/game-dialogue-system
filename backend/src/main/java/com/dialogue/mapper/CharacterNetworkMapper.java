package com.dialogue.mapper;

import org.apache.ibatis.annotations.*;

@Mapper
public interface CharacterNetworkMapper {
    @Select("SELECT graph_json FROM character_network WHERE project_id = #{project}")
    String find(@Param("project") long project);

    @Insert("""
        INSERT INTO character_network(project_id, graph_json) VALUES(#{project}, #{json})
        ON DUPLICATE KEY UPDATE graph_json = #{json}
        """)
    void store(@Param("project") long project, @Param("json") String json);
}
