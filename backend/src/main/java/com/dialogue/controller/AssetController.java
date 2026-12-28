package com.dialogue.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dialogue.common.Result;
import com.dialogue.mapper.ProjectMapper;
import org.springframework.transaction.annotation.Transactional;
import com.dialogue.entity.GameCharacter;
import com.dialogue.entity.GameGlossary;
import com.dialogue.entity.SensitiveWord;
import com.dialogue.mapper.GameCharacterMapper;
import com.dialogue.mapper.GameGlossaryMapper;
import com.dialogue.mapper.SensitiveWordMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import com.dialogue.service.CharacterImageService;
import com.dialogue.service.CharacterNetworkService;
import com.dialogue.service.CharacterNetworkService.Graph;
import org.springframework.http.ResponseEntity;
import org.springframework.util.Assert;

import java.util.List;
import java.util.HashSet;

/**
 * 角色库、术语库与敏感词库管理接口 (二期扩展模块)
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AssetController {
    private final ProjectMapper projects;
    private final CharacterImageService images;
    private final CharacterNetworkService networks;

    @GetMapping("/projects/{project}/character-network")
    public Result<Graph> network(@PathVariable long project) {
        return Result.ok(networks.load(project));
    }

    @PutMapping("/projects/{project}/character-network")
    public Result<Long> saveNetwork(@PathVariable long project, @RequestBody Graph graph) {
        return networks.save(project, graph);
    }

    @GetMapping("/characters/{id}/images/{kind}")
    public ResponseEntity<byte[]> image(@PathVariable long id, @PathVariable String kind,
                                        @RequestParam long projectId, @RequestParam String v) {
        return images.read(id, projectId, kind, v);
    }

    private final GameCharacterMapper characterMapper;
    private final GameGlossaryMapper glossaryMapper;
    private final SensitiveWordMapper sensitiveWordMapper;

    // ---- 角色库 ----
    @GetMapping("/characters")
    public Result<List<GameCharacter>> listCharacters(@RequestParam Long projectId) {
        return Result.ok(characterMapper.selectList(
                new LambdaQueryWrapper<GameCharacter>().eq(GameCharacter::getProjectId, projectId)
                        .last("ORDER BY sort_order, id")));
    }

    public record CharacterOrder(List<Long> previous, List<Long> ordered) {}

    @Transactional
    @PutMapping("/projects/{project}/character-order")
    public Result<Void> reorderCharacters(@PathVariable long project, @RequestBody CharacterOrder order) {
        projects.requireForWrite(project);
        List<Long> current = characterMapper.orderedIds(project);
        if (!current.equals(order.previous())) {
            return Result.fail(409, "角色列表已变化，请按最新列表重新排序");
        }
        List<Long> next = order.ordered();
        Assert.isTrue(next != null && current.size() == next.size()
                && new HashSet<>(current).equals(new HashSet<>(next)), "角色不能缺失、重复或跨项目");
        if (!current.equals(next)) characterMapper.reorder(project, next);
        return Result.ok();
    }

    @Transactional
    @PostMapping("/characters")
    public Result<GameCharacter> createCharacter(@RequestBody GameCharacter ch) {
        projects.requireForWrite(ch.getProjectId());
        ch.setId(null);
        validateCard(ch);
        characterMapper.insert(ch);
        images.apply(ch);
        return Result.ok(characterMapper.selectById(ch.getId()));
    }

    private void validateCard(GameCharacter ch) {
        Assert.hasText(ch.getCharCode(), "请输入角色编码");
        Assert.hasText(ch.getName(), "请输入角色名称");
        ch.setCharCode(ch.getCharCode().strip());
        ch.setName(ch.getName().strip());
        ch.setCreatedAt(null);
        Assert.isTrue(ch.getCharCode().length() <= 50 && ch.getName().length() <= 80, "编码或名称过长");
        Assert.isTrue(ch.getPortrait() == null || (ch.getPortrait() >= 0 && ch.getPortrait() < 9), "头像不存在");
        Assert.isTrue(ch.getAvatarColor() == null || ch.getAvatarColor().matches("#[a-fA-F0-9]{6}"), "标识色格式错误");
        checkLength(ch.getRoleType(), 40);
        checkLength(ch.getKeywords(), 255);
        checkLength(ch.getPersonality(), 255);
        checkLength(ch.getDescription(), 15000);
        checkLength(ch.getRelationships(), 4000);
        checkLength(ch.getSampleDialogue(), 4000);
        boolean duplicate = characterMapper.exists(new LambdaQueryWrapper<GameCharacter>()
                .eq(GameCharacter::getProjectId, ch.getProjectId())
                .ne(ch.getId() != null, GameCharacter::getId, ch.getId())
                .and(q -> q.eq(GameCharacter::getCharCode, ch.getCharCode())
                        .or().eq(GameCharacter::getName, ch.getName())));
        Assert.isTrue(!duplicate, "当前项目已有相同的角色编码或名称");
    }

    private void checkLength(String text, int max) {
        Assert.isTrue(text == null || text.length() <= max, "角色资料过长，请缩短后保存");
    }

    @Transactional
    @PutMapping("/characters/{id}")
    public Result<GameCharacter> updateCharacter(@PathVariable Long id, @RequestBody GameCharacter ch) {
        projects.requireForWrite(ch.getProjectId());
        GameCharacter previous = characterMapper.selectById(id);
        Assert.isTrue(previous != null && previous.getProjectId().equals(ch.getProjectId()), "项目内未找到该角色");
        ch.setId(id);
        validateCard(ch);
        Assert.isTrue(characterMapper.updateById(ch) == 1, "角色已被删除，请刷新后重试");
        images.apply(ch);
        return Result.ok(characterMapper.selectById(id));
    }

    @DeleteMapping("/characters/{id}")
    public Result<Void> deleteCharacter(@PathVariable Long id) {
        networks.deleteCharacter(id);
        return Result.ok();
    }

    // ---- 术语库 ----
    @GetMapping("/glossaries")
    public Result<List<GameGlossary>> listGlossaries(@RequestParam Long projectId) {
        return Result.ok(glossaryMapper.selectList(
                new LambdaQueryWrapper<GameGlossary>().eq(GameGlossary::getProjectId, projectId)));
    }

    @Transactional
    @PostMapping("/glossaries")
    public Result<GameGlossary> createGlossary(@RequestBody GameGlossary g) {
        projects.requireForWrite(g.getProjectId());
        g.setId(null);
        glossaryMapper.insert(g);
        return Result.ok(g);
    }

    @PutMapping("/glossaries/{id}")
    public Result<GameGlossary> updateGlossary(@PathVariable Long id, @RequestBody GameGlossary g) {
        g.setId(id);
        g.setProjectId(null);
        glossaryMapper.updateById(g);
        return Result.ok(g);
    }

    @DeleteMapping("/glossaries/{id}")
    public Result<Void> deleteGlossary(@PathVariable Long id) {
        glossaryMapper.deleteById(id);
        return Result.ok();
    }

    // ---- 敏感词库 ----
    @GetMapping("/sensitive-words")
    public Result<List<SensitiveWord>> listSensitiveWords() {
        return Result.ok(sensitiveWordMapper.selectList(null));
    }

    @PostMapping("/sensitive-words")
    public Result<SensitiveWord> createSensitiveWord(@RequestBody SensitiveWord sw) {
        sensitiveWordMapper.insert(sw);
        return Result.ok(sw);
    }

    @DeleteMapping("/sensitive-words/{id}")
    public Result<Void> deleteSensitiveWord(@PathVariable Long id) {
        sensitiveWordMapper.deleteById(id);
        return Result.ok();
    }
}
