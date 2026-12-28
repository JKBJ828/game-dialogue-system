package com.dialogue.controller;

import com.dialogue.common.Result;
import com.dialogue.entity.ExtDataSource;
import com.dialogue.service.ExternalSyncService;
import com.dialogue.service.LocalPathPickerService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.net.InetAddress;
import java.util.Map;

/**
 * 外部游戏 JSON 数据源导入、分类/表头映射管理与无损写回接口。
 */
@RestController
@RequestMapping("/api/external")
@RequiredArgsConstructor
public class ExternalSyncController {

    private final ExternalSyncService syncService;
    private final LocalPathPickerService pathPickerService;

    @PostMapping("/browse-path")
    public Result<Map<String, Object>> browsePath(
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) throws Exception {
        String remoteAddr = request == null ? "" : request.getRemoteAddr();
        if (!isLoopback(remoteAddr)) {
            return Result.fail("仅本机运行时支持弹出系统选择框，请直接输入路径");
        }
        String mode = body != null && body.get("mode") != null ? String.valueOf(body.get("mode")) : "directory";
        String initialPath = body != null && body.get("initialPath") != null ? String.valueOf(body.get("initialPath")) : "";
        return Result.ok(pathPickerService.browse(mode, initialPath));
    }

    private boolean isLoopback(String addr) {
        if (addr == null || addr.isBlank()) return false;
        try {
            return InetAddress.getByName(addr).isLoopbackAddress();
        } catch (Exception e) {
            return false;
        }
    }

    @GetMapping("/projects/{projectId}")
    public Result<Map<String, Object>> listBindings(@PathVariable Long projectId) {
        return Result.ok(syncService.listProjectBindings(projectId));
    }

    @PostMapping("/projects/{projectId}/import")
    public Result<Map<String, Object>> importJson(
            @PathVariable Long projectId,
            @RequestBody Map<String, Object> body) throws Exception {
        String filePath = body.get("path") == null ? "" : String.valueOf(body.get("path"));
        String categoryName = body.get("categoryName") == null ? "" : String.valueOf(body.get("categoryName"));
        String preset = body.get("presetType") == null ? "auto" : String.valueOf(body.get("presetType"));
        return Result.ok(syncService.importFromPath(projectId, filePath, categoryName, preset, Boolean.TRUE.equals(body.get("includeAll"))));
    }

    @PostMapping("/sources/{sourceId}/reimport")
    public Result<Map<String, Object>> reimport(@PathVariable Long sourceId) throws Exception {
        return Result.ok(syncService.reimportSource(sourceId));
    }

    @PutMapping("/sources/{sourceId}")
    public Result<ExtDataSource> updateSource(
            @PathVariable Long sourceId,
            @RequestBody Map<String, Object> body) throws Exception {
        return Result.ok(syncService.updateSource(sourceId, body));
    }

    @DeleteMapping("/sources/{sourceId}")
    public Result<Void> deleteSource(
            @PathVariable Long sourceId,
            @RequestParam(defaultValue = "false") boolean deleteChapters) {
        syncService.deleteSource(sourceId, deleteChapters);
        return Result.ok();
    }

    @PutMapping("/chapters/{chapterId}/meta")
    public Result<Map<String, Object>> updateChapterMeta(
            @PathVariable Long chapterId,
            @RequestBody Map<String, Object> body) throws Exception {
        return Result.ok(syncService.updateChapterMeta(chapterId, body));
    }

    @PostMapping("/chapters/{chapterId}/writeback")
    public Result<Map<String, Object>> writeBack(
            @PathVariable Long chapterId,
            @RequestParam(defaultValue = "false") boolean onlyAuto) {
        return Result.ok(syncService.writeBackChapter(chapterId, onlyAuto));
    }
}
