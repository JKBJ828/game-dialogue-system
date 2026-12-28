package com.dialogue.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dialogue.entity.Project;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.util.Assert;

import java.util.List;

@Mapper
public interface ProjectMapper extends BaseMapper<Project> {
    @Select("""
        SELECT p.* FROM sys_project p
        ORDER BY EXISTS (SELECT 1 FROM dialogue_chapter c WHERE c.project_id = p.id) DESC, p.id DESC
        """)
    List<Project> listForWorkspace();

    @Select("SELECT id FROM sys_project WHERE id = #{id} FOR UPDATE")
    Long lockById(@Param("id") Long id);

    // 创建下级记录与删除项目使用同一行锁，避免检查后项目被删除。
    default void requireForWrite(Long id) {
        Assert.isTrue(id != null && lockById(id) != null, "项目不存在");
    }
}
