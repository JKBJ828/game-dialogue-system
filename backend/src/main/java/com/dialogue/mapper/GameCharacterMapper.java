package com.dialogue.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dialogue.entity.GameCharacter;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface GameCharacterMapper extends BaseMapper<GameCharacter> {
    @Select("SELECT id FROM game_character WHERE project_id=#{project} ORDER BY sort_order, id")
    List<Long> orderedIds(@Param("project") long project);

    @Update("""
        <script>
        UPDATE game_character SET sort_order = CASE id
        <foreach collection="ids" item="id" index="pos">
          WHEN #{id} THEN #{pos}
        </foreach>
        ELSE sort_order END WHERE project_id=#{project}
        </script>
        """)
    void reorder(@Param("project") long project, @Param("ids") List<Long> ids);

    record ImageRow(byte[] content) {}

    @Select("""
        <script>
        SELECT <choose><when test="avatar">avatar_image</when><otherwise>sprite_image</otherwise></choose> AS content
        FROM game_character WHERE id=#{id} AND project_id=#{projectId}
        AND <choose><when test="avatar">avatar_version</when><otherwise>sprite_version</otherwise></choose> = #{version}
        </script>
        """)
    ImageRow readImage(@Param("id") long id, @Param("projectId") long projectId,
                       @Param("avatar") boolean avatar, @Param("version") String version);

    @Update("""
        <script>
        UPDATE game_character SET
        <choose>
          <when test="avatar">avatar_image=#{content,jdbcType=BLOB}, avatar_version=#{version,jdbcType=VARCHAR}</when>
          <otherwise>sprite_image=#{content,jdbcType=BLOB}, sprite_version=#{version,jdbcType=VARCHAR}</otherwise>
        </choose>
        WHERE id=#{id} AND project_id=#{projectId}
        </script>
        """)
    int writeImage(@Param("id") long id, @Param("projectId") long projectId, @Param("avatar") boolean avatar,
                   @Param("content") byte[] content, @Param("version") String version);
}
