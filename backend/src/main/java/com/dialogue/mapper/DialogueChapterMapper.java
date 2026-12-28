package com.dialogue.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dialogue.entity.DialogueChapter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DialogueChapterMapper extends BaseMapper<DialogueChapter> {
    @Select("SELECT * FROM dialogue_chapter WHERE id = #{id} FOR UPDATE")
    DialogueChapter lockById(Long id);
}
