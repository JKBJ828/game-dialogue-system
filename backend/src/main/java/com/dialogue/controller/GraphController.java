package com.dialogue.controller;

import com.dialogue.common.Result;
import com.dialogue.entity.DialogueEdge;
import com.dialogue.entity.DialogueNode;
import com.dialogue.service.GraphWriteService;
import com.dialogue.service.ChapterGraphService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 对话节点与分支连线管理接口
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class GraphController {

    private final GraphWriteService writes;
    private final ChapterGraphService graphs;

    @PostMapping("/nodes")
    public Result<DialogueNode> createNode(@RequestBody DialogueNode node) {
        return Result.ok(writes.createNode(node));
    }

    @PutMapping("/nodes/{id}")
    public Result<DialogueNode> updateNode(@PathVariable Long id, @RequestBody DialogueNode node) {
        return Result.ok(writes.updateNode(id, node));
    }

    /** 画布拖拽后更新节点坐标 */
    @PutMapping("/nodes/{id}/position")
    public Result<Void> updatePosition(@PathVariable Long id, @RequestBody Map<String, Double> pos) {
        writes.move(id, pos.get("posX"), pos.get("posY"));
        return Result.ok();
    }

    @DeleteMapping("/nodes/{id}")
    public Result<Void> deleteNode(@PathVariable Long id) {
        writes.deleteNode(id);
        return Result.ok();
    }

    @PostMapping("/edges")
    public Result<DialogueEdge> createEdge(@RequestBody DialogueEdge edge) {
        return Result.ok(writes.saveEdge(null, edge));
    }

    @PutMapping("/edges/{id}")
    public Result<DialogueEdge> updateEdge(@PathVariable Long id, @RequestBody DialogueEdge edge) {
        return Result.ok(writes.saveEdge(id, edge));
    }

    @DeleteMapping("/edges/{id}")
    public Result<Void> deleteEdge(@PathVariable Long id) {
        writes.deleteEdge(id);
        return Result.ok();
    }

    @GetMapping("/chapters/{chapterId}/nodes")
    public Result<List<DialogueNode>> listNodes(@PathVariable Long chapterId) {
        return Result.ok(graphs.listNodes(chapterId));
    }

    @PutMapping("/chapters/{id}/positions")
    public Result<Void> layout(@PathVariable Long id, @RequestBody List<GraphWriteService.Position> positions) {
        writes.layout(id, positions);
        return Result.ok();
    }
}
