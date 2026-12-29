package com.dialogue.controller;

import com.dialogue.common.Result;
import com.dialogue.entity.GameItem;
import com.dialogue.service.ExternalSyncService;
import com.dialogue.service.GameItemService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * RPG Maker 风格游戏道具图鉴库管理与外部文件双向同步接口
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ItemController {

    private final GameItemService itemService;
    private final ExternalSyncService externalSyncService;

    public record ItemOrderReq(List<Long> previous, List<Long> ordered) {}
    public record ImportItemReq(String path) {}
    public record ReplaceNameReq(String oldName, String newName) {}

    @GetMapping("/items")
    public Result<Map<String, Object>> listItems(@RequestParam Long projectId) {
        return Result.ok(itemService.listProjectItems(projectId));
    }

    @PostMapping("/items")
    public Result<GameItem> createItem(@RequestBody GameItem item) throws IOException {
        return Result.ok(itemService.createItem(item));
    }

    @PutMapping("/items/{id}")
    public Result<GameItem> updateItem(@PathVariable Long id, @RequestBody GameItem item) {
        return Result.ok(itemService.updateItem(id, item));
    }

    @PostMapping("/items/{id}/writeback")
    public Result<GameItem> writeBackItem(@PathVariable Long id) throws IOException {
        return Result.ok(itemService.manualWriteBack(id));
    }

    @DeleteMapping("/items/{id}")
    public Result<Void> deleteItem(@PathVariable Long id) {
        itemService.deleteItem(id);
        return Result.ok();
    }

    @PutMapping("/projects/{projectId}/item-order")
    public Result<Void> reorderItems(@PathVariable Long projectId, @RequestBody ItemOrderReq req) {
        itemService.reorderItems(projectId, req.previous(), req.ordered());
        return Result.ok();
    }

    @PostMapping("/projects/{projectId}/items/import")
    public Result<Map<String, Object>> importItems(@PathVariable Long projectId,
                                                   @RequestBody(required = false) ImportItemReq req) throws IOException {
        if (req != null && req.path() != null && !req.path().isBlank()) {
            return Result.ok(itemService.importFromPath(projectId, req.path()));
        }
        return Result.ok(itemService.syncFromBoundDataDir(projectId));
    }

    @GetMapping("/items/{id}/references")
    public Result<List<GameItemService.ItemReference>> findReferences(@PathVariable Long id,
                                                                      @RequestParam Long projectId) {
        return Result.ok(itemService.findReferences(projectId, id));
    }

    @PostMapping("/projects/{projectId}/items/replace-name")
    public Result<Map<String, Object>> replaceName(@PathVariable Long projectId,
                                                   @RequestBody ReplaceNameReq req) {
        return Result.ok(itemService.replaceNameInDialogue(projectId, req.oldName(), req.newName(), externalSyncService));
    }

    @GetMapping("/items/{id}/media/{kind}")
    public ResponseEntity<byte[]> readMedia(@PathVariable Long id,
                                            @PathVariable String kind,
                                            @RequestParam Long projectId,
                                            @RequestParam(required = false, defaultValue = "0") String v) {
        return itemService.readMedia(id, projectId, kind);
    }
}
