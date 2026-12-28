package com.dialogue.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dialogue.common.Result;
import com.dialogue.mapper.ProjectMapper;
import org.springframework.transaction.annotation.Transactional;
import com.dialogue.entity.ChapterVersion;
import com.dialogue.entity.DialogueChapter;
import com.dialogue.mapper.DialogueChapterMapper;
import com.dialogue.service.GraphWriteService;
import com.dialogue.service.ChapterGraphService;
import com.dialogue.service.ChapterVersionService;
import com.dialogue.service.DialogueExportService;
import com.dialogue.service.IntegrityCheckService;
import com.dialogue.service.TextAuditService;
import com.dialogue.vo.GraphVO;
import com.dialogue.vo.IntegrityReportVO;
import com.dialogue.vo.TextAuditVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 章节管理、图查询、完整性检查、导出、台词审核与版本回滚接口
 */
@RestController
@RequestMapping("/api/chapters")
@RequiredArgsConstructor
public class ChapterController {
    private final ProjectMapper projects;

    private final DialogueChapterMapper chapterMapper;
    private final ChapterGraphService graphs;
    private final GraphWriteService writes;
    private final IntegrityCheckService integrityCheckService;
    private final DialogueExportService exportService;
    private final TextAuditService textAuditService;
    private final ChapterVersionService versionService;

    @GetMapping
    public Result<List<DialogueChapter>> list(@RequestParam Long projectId) {
        List<DialogueChapter> list = chapterMapper.selectList(
                new LambdaQueryWrapper<DialogueChapter>()
                        .eq(DialogueChapter::getProjectId, projectId)
                        .orderByAsc(DialogueChapter::getSortOrder, DialogueChapter::getId));
        return Result.ok(list);
    }

    @Transactional
    @PostMapping
    public Result<DialogueChapter> create(@RequestBody DialogueChapter chapter) {
        projects.requireForWrite(chapter.getProjectId());
        chapter.setId(null);
        chapter.setEntryNodeId(null);
        chapter.setVersionNo(1);
        if (chapter.getSortOrder() == null) chapter.setSortOrder(1);
        chapterMapper.insert(chapter);
        return Result.ok(chapter);
    }

    @PutMapping("/{id}")
    public Result<DialogueChapter> update(@PathVariable Long id, @RequestBody DialogueChapter chapter) {
        chapter.setId(id);
        chapter.setProjectId(null);
        chapter.setVersionNo(null);
        chapter.setEntryNodeId(null);
        chapterMapper.updateById(chapter);
        return Result.ok(chapterMapper.selectById(id));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        writes.deleteChapter(id);
        return Result.ok();
    }

    /** 获取章节完整对话流程图数据 */
    @GetMapping("/{id}/graph")
    public Result<GraphVO> getGraph(@PathVariable Long id) {
        return Result.ok(graphs.load(id));
    }

    /** 执行章节剧情完整性检查 */
    @GetMapping("/{id}/integrity-check")
    public Result<IntegrityReportVO> integrityCheck(@PathVariable Long id) {
        return Result.ok(integrityCheckService.checkChapter(id));
    }

    /** 导出为程序可读格式 (json / csv / lua) */
    @GetMapping("/{id}/export")
    public Result<Map<String, String>> export(
            @PathVariable Long id,
            @RequestParam(defaultValue = "json") String format) throws Exception {
        GraphVO graph = graphs.load(id);
        String content = exportService.export(graph, format);
        String filename = graph.getChapter().getChapterCode() + "." + format.toLowerCase();
        return Result.ok(Map.of("filename", filename, "format", format.toLowerCase(), "content", content));
    }

    /** 执行台词字数统计、敏感词及术语一致性检查 */
    @GetMapping("/{id}/audit")
    public Result<TextAuditVO> audit(
            @PathVariable Long id,
            @RequestParam(defaultValue = "60") int charLimit) {
        return Result.ok(textAuditService.auditChapter(id, charLimit));
    }

    /** 获取版本历史列表 */
    @GetMapping("/{id}/versions")
    public Result<List<ChapterVersion>> listVersions(@PathVariable Long id) {
        return Result.ok(versionService.listVersions(id));
    }

    /** 保存当前章节快照 */
    @PostMapping("/{id}/versions")
    public Result<ChapterVersion> createVersion(
            @PathVariable Long id,
            @RequestBody Map<String, String> body) throws Exception {
        ChapterVersion ver = versionService.createSnapshot(
                id,
                body.getOrDefault("versionTag", ""),
                body.getOrDefault("commitMessage", "保存剧情快照"),
                body.getOrDefault("createdBy", "主策划"));
        return Result.ok(ver);
    }

    /** 回滚到指定历史版本 */
    @PostMapping("/{id}/versions/{versionId}/rollback")
    public Result<Void> rollback(@PathVariable Long id, @PathVariable Long versionId) throws Exception {
        versionService.rollbackToVersion(id, versionId);
        return Result.ok();
    }
}
