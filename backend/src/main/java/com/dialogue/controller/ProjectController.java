package com.dialogue.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dialogue.common.Result;
import com.dialogue.entity.DialogueChapter;
import com.dialogue.entity.ExtDataSource;
import com.dialogue.entity.ExtChapterBinding;
import com.dialogue.mapper.ExtDataSourceMapper;
import com.dialogue.mapper.ExtChapterBindingMapper;
import com.dialogue.entity.Project;
import com.dialogue.mapper.DialogueChapterMapper;
import com.dialogue.mapper.ProjectMapper;
import com.dialogue.mapper.GameCharacterMapper;
import com.dialogue.mapper.GameGlossaryMapper;
import com.dialogue.mapper.GameItemMapper;
import com.dialogue.entity.GameCharacter;
import com.dialogue.entity.GameGlossary;
import com.dialogue.entity.GameItem;
import com.dialogue.service.GraphWriteService;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 游戏项目管理接口
 */
@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectMapper projectMapper;
    private final DialogueChapterMapper chapterMapper;
    private final GraphWriteService writes;
    private final ExtDataSourceMapper sources;
    private final ExtChapterBindingMapper bindings;

    private final GameCharacterMapper characters;
    private final GameGlossaryMapper glossaries;
    private final GameItemMapper items;

    @GetMapping
    public Result<List<Project>> list() {
        return Result.ok(projectMapper.listForWorkspace());
    }

    @PostMapping
    public Result<Project> create(@RequestBody Project project) {
        project.setId(null);
        if (project.getStatus() == null) {
            project.setStatus(1);
        }
        projectMapper.insert(project);
        return Result.ok(project);
    }

    @PutMapping("/{id}")
    public Result<Project> update(@PathVariable Long id, @RequestBody Project project) {
        project.setId(id);
        projectMapper.updateById(project);
        return Result.ok(projectMapper.selectById(id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id,
                               @RequestParam(defaultValue = "false") boolean cascade) {
        projectMapper.requireForWrite(id);
        var chapters = new LambdaQueryWrapper<DialogueChapter>().eq(DialogueChapter::getProjectId, id);
        var people = new LambdaQueryWrapper<GameCharacter>().eq(GameCharacter::getProjectId, id);
        var terms = new LambdaQueryWrapper<GameGlossary>().eq(GameGlossary::getProjectId, id);
        var itemQuery = new LambdaQueryWrapper<GameItem>().eq(GameItem::getProjectId, id);
        var sourceQuery = new LambdaQueryWrapper<ExtDataSource>().eq(ExtDataSource::getProjectId, id);
        // 保留旧接口的非空保护。仅在工作台确认整项删除后才传入 cascade=true。
        if (!cascade && (chapterMapper.exists(chapters) || characters.exists(people) || glossaries.exists(terms)
                || items.exists(itemQuery) || sources.exists(sourceQuery))) {
            return Result.fail(409, "项目仍有章节、角色、道具、术语或外部数据源，请先处理关联数据");
        }
        if (cascade) {
            for (DialogueChapter chapter : chapterMapper.selectList(chapters
                    .select(DialogueChapter::getId).orderByAsc(DialogueChapter::getId))) {
                writes.deleteChapter(chapter.getId());
            }
            // 同时清理旧版删除章节时可能留下的绑定，磁盘文件不参与删除。
            var ids = sources.selectList(sourceQuery).stream().map(ExtDataSource::getId).toList();
            if (!ids.isEmpty()) {
                bindings.delete(new LambdaQueryWrapper<ExtChapterBinding>().in(ExtChapterBinding::getSourceId, ids));
                sources.delete(sourceQuery);
            }
            characters.delete(people);
            glossaries.delete(terms);
            items.delete(itemQuery);
        }
        // character_network 通过项目外键级联删除，全局敏感词保留。
        projectMapper.deleteById(id);
        return Result.ok();
    }
}
