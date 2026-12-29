package com.dialogue.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dialogue.entity.*;
import com.dialogue.mapper.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.stream.Collectors;

/**
 * RPG Maker 风格游戏道具图鉴库服务：
 * 支持全量外部游戏道具表（items / collectibles / travel_shop / fake_shop / minigame 印章 / 通用 JSON & CSV）
 * 自动识别导入、图标映射、原位无损写回（保留原文件缩进/混排与全部程序数值字段）、跨章节引用追踪及批量改名联动。
 */
@Service
@RequiredArgsConstructor
public class GameItemService {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    public static final Set<String> VALID_CATEGORIES = Set.of(
            "consumable", "equipment", "key_item", "collectible", "stamp"
    );

    private static final Map<String, String> DEFAULT_SLOT_NAMES = Map.of(
            "weapon", "武器",
            "armor", "防具",
            "accessory", "饰品",
            "trinket", "披挂"
    );

    private static final Map<String, String> EFFECT_LABELS = Map.of(
            "add_exp", "经验",
            "add_gold", "金币",
            "add_unspent_points", "自由属性点"
    );

    private final ProjectMapper projectMapper;
    private final GameItemMapper itemMapper;
    private final ExtDataSourceMapper sourceMapper;
    private final DialogueChapterMapper chapterMapper;
    private final DialogueNodeMapper nodeMapper;
    private final DialogueEdgeMapper edgeMapper;
    private final ExtChapterBindingMapper bindingMapper;

    public record ItemReference(
            Long chapterId,
            String chapterCode,
            String chapterTitle,
            Long nodeId,
            String nodeKey,
            String speaker,
            String matchTerm,
            String matchLocation,
            String snippet
    ) {}

    public Map<String, Object> listProjectItems(Long projectId) {
        List<GameItem> items = itemMapper.listWithoutBlob(projectId);
        for (GameItem item : items) {
            decorateFlags(item);
        }
        String detectedDataDir = detectBoundDataDir(projectId);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("items", items);
        res.put("detectedDataDir", detectedDataDir);
        return res;
    }

    public String detectBoundDataDir(Long projectId) {
        List<ExtDataSource> sources = sourceMapper.selectList(
                new LambdaQueryWrapper<ExtDataSource>()
                        .eq(ExtDataSource::getProjectId, projectId)
                        .orderByAsc(ExtDataSource::getId));
        for (ExtDataSource src : sources) {
            if (!StringUtils.hasText(src.getFilePath())) continue;
            try {
                Path p = Path.of(src.getFilePath().trim()).toAbsolutePath().normalize();
                Path dir = Files.isDirectory(p) ? p : p.getParent();
                if (dir != null && Files.isDirectory(dir)) {
                    if (Files.isRegularFile(dir.resolve("items.json"))
                            || Files.isRegularFile(dir.resolve("collectibles.json"))) {
                        return dir.toString();
                    }
                }
            } catch (Exception ignored) {
            }
        }
        for (GameItem existing : itemMapper.listWithoutBlob(projectId)) {
            if (!StringUtils.hasText(existing.getSourceFile())) continue;
            try {
                Path p = Path.of(existing.getSourceFile().trim()).toAbsolutePath().normalize();
                if (p.getParent() != null && Files.isDirectory(p.getParent())) {
                    return p.getParent().toString();
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    @Transactional(rollbackFor = Exception.class)
    public GameItem createItem(GameItem draft) throws IOException {
        projectMapper.requireForWrite(draft.getProjectId());
        draft.setId(null);
        normalizeAndValidate(draft);
        if (draft.getSortOrder() == null) {
            List<Long> ids = itemMapper.orderedIds(draft.getProjectId());
            draft.setSortOrder((ids.size() + 1) * 10);
        }
        applyIconUploadInMemory(draft, null);

        if (Boolean.TRUE.equals(draft.getAppendToSource())) {
            appendNewItemToBoundJson(draft);
        } else if (!StringUtils.hasText(draft.getLastSyncStatus())) {
            draft.setLastSyncStatus("LOCAL");
            draft.setLastSyncMessage("工作台本地创建");
        }
        if (draft.getAutoWriteback() == null) {
            draft.setAutoWriteback(StringUtils.hasText(draft.getSourceFile()) ? 1 : 0);
        }
        itemMapper.insert(draft);
        GameItem saved = itemMapper.selectById(draft.getId());
        decorateFlags(saved);
        return saved;
    }

    @Transactional(rollbackFor = Exception.class)
    public GameItem updateItem(Long id, GameItem draft) {
        projectMapper.requireForWrite(draft.getProjectId());
        GameItem existing = itemMapper.selectById(id);
        Assert.isTrue(existing != null && existing.getProjectId().equals(draft.getProjectId()), "项目内未找到该道具");

        draft.setId(id);
        if (!StringUtils.hasText(draft.getItemCode())) {
            draft.setItemCode(existing.getItemCode());
        }
        // 已绑定外部文件的条目锁定编码、文件路径与定位元数据，防止主表与商店表引用失配
        if (StringUtils.hasText(existing.getSourceFile())) {
            draft.setItemCode(existing.getItemCode());
            draft.setSourceFile(existing.getSourceFile());
            draft.setSourceMetaJson(existing.getSourceMetaJson());
            draft.setShopSourceFile(existing.getShopSourceFile());
            draft.setIconPath(existing.getIconPath());
            draft.setIllustrationPath(existing.getIllustrationPath());
            if (!StringUtils.hasText(draft.getStatsSummary())) {
                draft.setStatsSummary(existing.getStatsSummary());
            }
            if (draft.getPriceGold() == null) {
                draft.setPriceGold(existing.getPriceGold());
            }
        }
        if (draft.getSortOrder() == null) {
            draft.setSortOrder(existing.getSortOrder());
        }
        if (draft.getAutoWriteback() == null) {
            draft.setAutoWriteback(existing.getAutoWriteback() == null ? 1 : existing.getAutoWriteback());
        }

        normalizeAndValidate(draft);
        applyIconUploadInMemory(draft, existing);

        if (StringUtils.hasText(draft.getSourceFile()) && draft.getAutoWriteback() != null && draft.getAutoWriteback() == 1) {
            try {
                boolean changed = writeBackToDisk(draft);
                draft.setLastSyncStatus("SYNCED");
                draft.setLastSyncMessage(changed ? "已无损写回原文件" : "与原文件一致");
            } catch (Exception ex) {
                draft.setLastSyncStatus("ERROR");
                draft.setLastSyncMessage("写回失败: " + ex.getMessage());
            }
        } else if (StringUtils.hasText(draft.getSourceFile())) {
            draft.setLastSyncStatus("IMPORTED");
            draft.setLastSyncMessage("已保存至工作台（手动写回模式）");
        } else {
            draft.setLastSyncStatus("LOCAL");
            draft.setLastSyncMessage("已保存至工作台");
        }

        itemMapper.updateById(draft);
        GameItem saved = itemMapper.selectById(id);
        decorateFlags(saved);
        return saved;
    }

    @Transactional(rollbackFor = Exception.class)
    public GameItem manualWriteBack(Long id) throws IOException {
        GameItem existing = itemMapper.selectById(id);
        Assert.notNull(existing, "道具不存在");
        projectMapper.requireForWrite(existing.getProjectId());
        Assert.isTrue(StringUtils.hasText(existing.getSourceFile()), "该道具为工作台本地条目，未绑定外部文件");
        boolean changed = writeBackToDisk(existing);
        existing.setLastSyncStatus("SYNCED");
        existing.setLastSyncMessage(changed ? "已手动无损写回原文件" : "原文件内容已是最新");
        itemMapper.updateById(existing);
        decorateFlags(existing);
        return existing;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteItem(Long id) {
        GameItem existing = itemMapper.selectById(id);
        if (existing == null) return;
        projectMapper.requireForWrite(existing.getProjectId());
        itemMapper.deleteById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void reorderItems(Long projectId, List<Long> previous, List<Long> ordered) {
        projectMapper.requireForWrite(projectId);
        List<Long> current = itemMapper.orderedIds(projectId);
        Assert.isTrue(current.equals(previous), "道具列表已变化，请刷新后重试");
        Assert.isTrue(ordered != null && current.size() == ordered.size()
                && new HashSet<>(current).equals(new HashSet<>(ordered)), "排序列表包含缺失或非法道具ID");
        for (int i = 0; i < ordered.size(); i++) {
            itemMapper.updateSortOrder(projectId, ordered.get(i), (i + 1) * 10);
        }
    }

    /**
     * 查询某件道具在整个项目所有章节节点与分支选项中的出场提及记录
     */
    public List<ItemReference> findReferences(Long projectId, Long itemId) {
        GameItem item = itemMapper.selectById(itemId);
        Assert.isTrue(item != null && item.getProjectId().equals(projectId), "未找到该道具");

        List<String> terms = new ArrayList<>();
        if (StringUtils.hasText(item.getName())) terms.add(item.getName().trim());
        if (StringUtils.hasText(item.getItemCode()) && !terms.contains(item.getItemCode().trim())) {
            terms.add(item.getItemCode().trim());
        }
        if (StringUtils.hasText(item.getAliases())) {
            for (String alias : item.getAliases().split("[,，]")) {
                String t = alias.trim();
                if (!t.isEmpty() && !terms.contains(t)) terms.add(t);
            }
        }
        if (terms.isEmpty()) return Collections.emptyList();

        List<DialogueChapter> chapters = chapterMapper.selectList(
                new LambdaQueryWrapper<DialogueChapter>()
                        .eq(DialogueChapter::getProjectId, projectId)
                        .orderByAsc(DialogueChapter::getSortOrder, DialogueChapter::getId));
        if (chapters.isEmpty()) return Collections.emptyList();

        Map<Long, DialogueChapter> chMap = chapters.stream()
                .collect(Collectors.toMap(DialogueChapter::getId, c -> c, (a, b) -> a, LinkedHashMap::new));
        List<Long> chIds = new ArrayList<>(chMap.keySet());

        List<DialogueNode> nodes = nodeMapper.selectList(
                new LambdaQueryWrapper<DialogueNode>()
                        .in(DialogueNode::getChapterId, chIds)
                        .orderByAsc(DialogueNode::getChapterId, DialogueNode::getId));
        Map<Long, DialogueNode> nodeById = nodes.stream()
                .collect(Collectors.toMap(DialogueNode::getId, n -> n));

        List<DialogueEdge> edges = edgeMapper.selectList(
                new LambdaQueryWrapper<DialogueEdge>()
                        .in(DialogueEdge::getChapterId, chIds)
                        .orderByAsc(DialogueEdge::getChapterId, DialogueEdge::getSortOrder, DialogueEdge::getId));

        List<ItemReference> hits = new ArrayList<>();
        for (DialogueNode node : nodes) {
            DialogueChapter ch = chMap.get(node.getChapterId());
            if (ch == null) continue;
            String content = node.getContent() == null ? "" : node.getContent();
            String remark = node.getRemark() == null ? "" : node.getRemark();
            for (String term : terms) {
                if (content.contains(term)) {
                    hits.add(new ItemReference(
                            ch.getId(), ch.getChapterCode(), ch.getTitle(),
                            node.getId(), node.getNodeKey(),
                            StringUtils.hasText(node.getSpeaker()) ? node.getSpeaker() : "旁白",
                            term, "台词正文", clipSnippet(content, term)));
                    break;
                } else if (remark.contains(term)) {
                    hits.add(new ItemReference(
                            ch.getId(), ch.getChapterCode(), ch.getTitle(),
                            node.getId(), node.getNodeKey(),
                            StringUtils.hasText(node.getSpeaker()) ? node.getSpeaker() : "旁白",
                            term, "演出备注", clipSnippet(remark, term)));
                    break;
                }
            }
        }
        for (DialogueEdge edge : edges) {
            DialogueChapter ch = chMap.get(edge.getChapterId());
            DialogueNode src = nodeById.get(edge.getSourceNodeId());
            if (ch == null || src == null) continue;
            String opt = edge.getOptionText() == null ? "" : edge.getOptionText();
            String cond = edge.getConditionExpr() == null ? "" : edge.getConditionExpr();
            for (String term : terms) {
                if (opt.contains(term)) {
                    hits.add(new ItemReference(
                            ch.getId(), ch.getChapterCode(), ch.getTitle(),
                            src.getId(), src.getNodeKey(),
                            "选项分支", term, "选项文案", clipSnippet(opt, term)));
                    break;
                } else if (cond.contains(term)) {
                    hits.add(new ItemReference(
                            ch.getId(), ch.getChapterCode(), ch.getTitle(),
                            src.getId(), src.getNodeKey(),
                            "条件表达式", term, "触发条件", clipSnippet(cond, term)));
                    break;
                }
            }
        }
        return hits;
    }

    /**
     * 道具定名修改后，一键批量替换全项目章节台词与分支选项中的旧名称
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> replaceNameInDialogue(Long projectId, String oldName, String newName,
                                                     ExternalSyncService externalSyncService) {
        projectMapper.requireForWrite(projectId);
        Assert.hasText(oldName, "旧名称不能为空");
        Assert.hasText(newName, "新名称不能为空");
        String from = oldName.trim();
        String to = newName.trim();
        Assert.isTrue(!from.equals(to), "新旧名称相同，无需替换");

        List<DialogueChapter> chapters = chapterMapper.selectList(
                new LambdaQueryWrapper<DialogueChapter>().eq(DialogueChapter::getProjectId, projectId));
        int updatedNodes = 0;
        int updatedEdges = 0;
        Set<Long> touchedChapterIds = new LinkedHashSet<>();

        for (DialogueChapter ch : chapters) {
            List<DialogueNode> nodes = nodeMapper.selectList(
                    new LambdaQueryWrapper<DialogueNode>().eq(DialogueNode::getChapterId, ch.getId()));
            for (DialogueNode n : nodes) {
                if (n.getContent() != null && n.getContent().contains(from)) {
                    n.setContent(n.getContent().replace(from, to));
                    nodeMapper.updateById(n);
                    updatedNodes++;
                    touchedChapterIds.add(ch.getId());
                }
            }
            List<DialogueEdge> edges = edgeMapper.selectList(
                    new LambdaQueryWrapper<DialogueEdge>().eq(DialogueEdge::getChapterId, ch.getId()));
            for (DialogueEdge e : edges) {
                if (e.getOptionText() != null && e.getOptionText().contains(from)) {
                    e.setOptionText(e.getOptionText().replace(from, to));
                    edgeMapper.updateById(e);
                    updatedEdges++;
                    touchedChapterIds.add(ch.getId());
                }
            }
        }

        int syncedChapters = 0;
        if (externalSyncService != null) {
            for (Long chId : touchedChapterIds) {
                ExtChapterBinding binding = bindingMapper.selectOne(
                        new LambdaQueryWrapper<ExtChapterBinding>().eq(ExtChapterBinding::getChapterId, chId));
                if (binding != null) {
                    try {
                        Map<String, Object> wb = externalSyncService.writeBackChapter(chId, true);
                        if ("SYNCED".equals(wb.get("status"))) syncedChapters++;
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("updatedNodes", updatedNodes);
        res.put("updatedEdges", updatedEdges);
        res.put("touchedChapters", touchedChapterIds.size());
        res.put("syncedChapters", syncedChapters);
        return res;
    }

    /**
     * 读取道具图标或拾遗物插画（优先返回自定义上传图标，其次读取映射的本机游戏图片资产）
     */
    public ResponseEntity<byte[]> readMedia(Long id, Long projectId, String kind) {
        GameItem item = itemMapper.selectById(id);
        if (item == null || !item.getProjectId().equals(projectId)) {
            return ResponseEntity.notFound().build();
        }
        try {
            if ("illustration".equals(kind)) {
                if (!StringUtils.hasText(item.getIllustrationPath())) {
                    return ResponseEntity.notFound().build();
                }
                return serveLocalImage(Path.of(item.getIllustrationPath()));
            }
            if (item.getIconImage() != null && item.getIconImage().length > 0) {
                byte[] bytes = item.getIconImage();
                MediaType mt = (bytes.length > 1 && bytes[0] == (byte) 0x89) ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
                return ResponseEntity.ok()
                        .contentType(mt)
                        .header("X-Content-Type-Options", "nosniff")
                        .cacheControl(CacheControl.noCache().cachePrivate())
                        .body(bytes);
            }
            if (StringUtils.hasText(item.getIconPath())) {
                return serveLocalImage(Path.of(item.getIconPath()));
            }
        } catch (Exception ignored) {
        }
        return ResponseEntity.notFound().build();
    }

    private ResponseEntity<byte[]> serveLocalImage(Path rawPath) throws IOException {
        Path p = rawPath.toAbsolutePath().normalize();
        String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!Files.isRegularFile(p) || !(lower.endsWith(".png") || lower.endsWith(".jpg")
                || lower.endsWith(".jpeg") || lower.endsWith(".webp"))) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = Files.readAllBytes(p);
        MediaType mt = lower.endsWith(".png") ? MediaType.IMAGE_PNG
                : lower.endsWith(".webp") ? MediaType.parseMediaType("image/webp")
                : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok()
                .contentType(mt)
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(bytes);
    }

    // =========================================================================
    // 外部目录 / JSON / CSV 全量道具导入
    // =========================================================================

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> syncFromBoundDataDir(Long projectId) throws IOException {
        String dir = detectBoundDataDir(projectId);
        Assert.hasText(dir, "当前项目尚未绑定包含道具表的游戏数据目录，请手动选择目录或 JSON/CSV 文件导入");
        return importFromPath(projectId, dir);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importFromPath(Long projectId, String rawPath) throws IOException {
        return importFromPath(projectId, rawPath, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importFromPath(Long projectId, String rawPath, boolean allowEmpty) throws IOException {
        projectMapper.requireForWrite(projectId);
        Assert.hasText(rawPath, "请输入本机游戏数据目录或道具 JSON/CSV 文件路径");
        Path target = Path.of(rawPath.trim()).toAbsolutePath().normalize();
        Assert.isTrue(Files.exists(target), "路径不存在: " + target);

        Path baseDir = Files.isDirectory(target) ? target : target.getParent();
        Map<String, String> setNames = loadEquipmentSetNames(baseDir);
        Map<String, ShopProductInfo> shopProducts = loadTravelShopProducts(baseDir);

        List<ParsedExternalItem> parsed = new ArrayList<>();
        List<String> scannedFiles = new ArrayList<>();

        if (Files.isDirectory(target)) {
            Path itemsFile = target.resolve("items.json");
            if (Files.isRegularFile(itemsFile)) {
                parsed.addAll(parseItemsJson(itemsFile, baseDir, setNames, shopProducts));
                scannedFiles.add("items.json");
            }
            Path collectiblesFile = target.resolve("collectibles.json");
            if (Files.isRegularFile(collectiblesFile)) {
                parsed.addAll(parseCollectiblesJson(collectiblesFile, baseDir));
                scannedFiles.add("collectibles.json");
            }
            Path fakeShopFile = target.resolve("fake_shop.json");
            if (Files.isRegularFile(fakeShopFile)) {
                parsed.addAll(parseFakeShopJson(fakeShopFile));
                scannedFiles.add("fake_shop.json");
            }
            try (var stream = Files.list(target)) {
                List<Path> minigames = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> {
                            String fn = p.getFileName().toString().toLowerCase(Locale.ROOT);
                            return fn.startsWith("minigame_") && fn.endsWith(".json");
                        })
                        .sorted()
                        .toList();
                for (Path mg : minigames) {
                    List<ParsedExternalItem> stamps = parseMinigameStampsJson(mg);
                    if (!stamps.isEmpty()) {
                        parsed.addAll(stamps);
                        scannedFiles.add(mg.getFileName().toString());
                    }
                }
            }
            // 若该目录不是标准命名结构，则回退扫描其中可识别为道具表的 JSON / CSV
            if (parsed.isEmpty()) {
                try (var stream = Files.list(target)) {
                    for (Path f : stream.filter(Files::isRegularFile).sorted().toList()) {
                        String fn = f.getFileName().toString().toLowerCase(Locale.ROOT);
                        if (fn.endsWith(".json") || fn.endsWith(".csv")) {
                            List<ParsedExternalItem> gen = parseSingleItemFile(f, baseDir, setNames, shopProducts);
                            if (!gen.isEmpty()) {
                                parsed.addAll(gen);
                                scannedFiles.add(f.getFileName().toString());
                            }
                        }
                    }
                }
            }
        } else {
            parsed.addAll(parseSingleItemFile(target, baseDir, setNames, shopProducts));
            scannedFiles.add(target.getFileName().toString());
        }

        if (parsed.isEmpty() && allowEmpty) {
            Map<String, Object> emptySummary = new LinkedHashMap<>();
            emptySummary.put("totalParsed", 0);
            emptySummary.put("created", 0);
            emptySummary.put("updated", 0);
            emptySummary.put("scannedFiles", scannedFiles);
            emptySummary.put("items", Collections.emptyList());
            return emptySummary;
        }
        Assert.isTrue(!parsed.isEmpty(), "未在目标路径中识别到可导入的道具条目: " + target);

        List<GameItem> existingList = itemMapper.selectList(
                new LambdaQueryWrapper<GameItem>().eq(GameItem::getProjectId, projectId));
        Map<String, GameItem> existingByCode = existingList.stream()
                .collect(Collectors.toMap(GameItem::getItemCode, it -> it, (a, b) -> a));

        int created = 0;
        int updated = 0;
        int nextSort = existingList.stream()
                .mapToInt(it -> it.getSortOrder() == null || it.getSortOrder() > 1_000_000 ? 0 : it.getSortOrder())
                .max().orElse(0);

        for (ParsedExternalItem ext : parsed) {
            GameItem prev = existingByCode.get(ext.itemCode);
            if (prev == null) {
                nextSort += 10;
                GameItem entity = new GameItem();
                entity.setProjectId(projectId);
                entity.setItemCode(ext.itemCode);
                entity.setName(ext.name);
                entity.setAliases("");
                entity.setCategory(ext.category);
                entity.setSubCategory(ext.subCategory);
                entity.setDescription(ext.description);
                entity.setFlavorText(ext.flavorText);
                entity.setShopFlavorText(ext.shopFlavorText);
                entity.setNoteTags("");
                entity.setPriceGold(ext.priceGold);
                entity.setStatsSummary(ext.statsSummary);
                entity.setIconPath(ext.iconPath);
                entity.setIllustrationPath(ext.illustrationPath);
                entity.setSourceFile(ext.sourceFile);
                entity.setShopSourceFile(ext.shopSourceFile);
                entity.setSourceMetaJson(ext.sourceMetaJson);
                entity.setAutoWriteback(1);
                entity.setLastSyncStatus("IMPORTED");
                entity.setLastSyncMessage("已从 " + Path.of(ext.sourceFile).getFileName() + " 导入");
                entity.setSortOrder(nextSort);
                itemMapper.insert(entity);
                existingByCode.put(ext.itemCode, entity);
                created++;
            } else {
                prev.setName(ext.name);
                prev.setCategory(ext.category);
                prev.setSubCategory(ext.subCategory);
                if (StringUtils.hasText(ext.description) || !StringUtils.hasText(prev.getDescription())) {
                    prev.setDescription(ext.description);
                }
                prev.setFlavorText(ext.flavorText);
                prev.setShopFlavorText(ext.shopFlavorText);
                prev.setPriceGold(ext.priceGold);
                prev.setStatsSummary(ext.statsSummary);
                prev.setIconPath(ext.iconPath);
                prev.setIllustrationPath(ext.illustrationPath);
                prev.setSourceFile(ext.sourceFile);
                prev.setShopSourceFile(ext.shopSourceFile);
                prev.setSourceMetaJson(ext.sourceMetaJson);
                prev.setLastSyncStatus("IMPORTED");
                prev.setLastSyncMessage("已从 " + Path.of(ext.sourceFile).getFileName() + " 重新同步");
                itemMapper.updateById(prev);
                updated++;
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalParsed", parsed.size());
        summary.put("created", created);
        summary.put("updated", updated);
        summary.put("scannedFiles", scannedFiles);
        summary.put("items", listProjectItems(projectId).get("items"));
        return summary;
    }

    private record ShopProductInfo(int priceGold, int stockPerDay, String flavorText, String filePath) {}

    private static class ParsedExternalItem {
        String itemCode;
        String name;
        String category;
        String subCategory = "";
        String description = "";
        String flavorText = "";
        String shopFlavorText = "";
        Integer priceGold;
        String statsSummary = "";
        String iconPath = "";
        String illustrationPath = "";
        String sourceFile = "";
        String shopSourceFile = "";
        String sourceMetaJson = "{}";
    }

    private Map<String, String> loadEquipmentSetNames(Path baseDir) {
        if (baseDir == null) return Collections.emptyMap();
        Path f = baseDir.resolve("equipment_sets.json");
        if (!Files.isRegularFile(f)) return Collections.emptyMap();
        try {
            JsonNode root = MAPPER.readTree(Files.readString(f, StandardCharsets.UTF_8));
            JsonNode sets = root.path("sets");
            if (!sets.isObject()) return Collections.emptyMap();
            Map<String, String> out = new LinkedHashMap<>();
            sets.fields().forEachRemaining(e -> {
                String nm = e.getValue().path("name").asText(e.getKey());
                int maxP = e.getValue().path("max_pieces").asInt(0);
                out.put(e.getKey(), maxP > 0 ? nm + "(" + maxP + "件套)" : nm);
            });
            return out;
        } catch (Exception ignored) {
            return Collections.emptyMap();
        }
    }

    private Map<String, ShopProductInfo> loadTravelShopProducts(Path baseDir) {
        if (baseDir == null) return Collections.emptyMap();
        Path f = baseDir.resolve("travel_shop.json");
        if (!Files.isRegularFile(f)) return Collections.emptyMap();
        try {
            JsonNode root = MAPPER.readTree(Files.readString(f, StandardCharsets.UTF_8));
            JsonNode products = root.path("products");
            if (!products.isArray()) return Collections.emptyMap();
            Map<String, ShopProductInfo> out = new LinkedHashMap<>();
            for (JsonNode p : products) {
                String itemId = p.path("item_id").asText("");
                if (!itemId.isEmpty()) {
                    out.put(itemId, new ShopProductInfo(
                            p.path("price_gold").asInt(0),
                            p.path("stock_per_day").asInt(0),
                            p.path("flavor_text").asText(""),
                            f.toAbsolutePath().normalize().toString()
                    ));
                }
            }
            return out;
        } catch (Exception ignored) {
            return Collections.emptyMap();
        }
    }

    private List<ParsedExternalItem> parseSingleItemFile(Path file, Path baseDir,
                                                         Map<String, String> setNames,
                                                         Map<String, ShopProductInfo> shopProducts) throws IOException {
        String fn = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (fn.equals("items.json")) return parseItemsJson(file, baseDir, setNames, shopProducts);
        if (fn.equals("collectibles.json")) return parseCollectiblesJson(file, baseDir);
        if (fn.equals("fake_shop.json")) return parseFakeShopJson(file);
        if (fn.startsWith("minigame_") && fn.endsWith(".json")) return parseMinigameStampsJson(file);
        if (fn.endsWith(".csv")) return parseGenericCsvItems(file);
        return parseGenericJsonItems(file, baseDir);
    }

    private List<ParsedExternalItem> parseItemsJson(Path file, Path baseDir,
                                                    Map<String, String> setNames,
                                                    Map<String, ShopProductInfo> shopProducts) throws IOException {
        JsonNode root = MAPPER.readTree(stripBom(Files.readString(file, StandardCharsets.UTF_8)));
        JsonNode arr = root.isArray() ? root : root.path("items");
        if (!arr.isArray()) return Collections.emptyList();

        Map<String, String> slotNames = new LinkedHashMap<>(DEFAULT_SLOT_NAMES);
        if (root.path("slot_names").isObject()) {
            root.path("slot_names").fields().forEachRemaining(e -> slotNames.put(e.getKey(), e.getValue().asText()));
        }
        Map<String, String> idToName = new LinkedHashMap<>();
        for (JsonNode row : arr) {
            String id = row.path("id").asText("");
            if (!id.isEmpty()) idToName.put(id, row.path("name").asText(id));
        }

        List<ParsedExternalItem> out = new ArrayList<>();
        for (JsonNode row : arr) {
            String id = row.path("id").asText("").trim();
            if (id.isEmpty()) continue;
            ParsedExternalItem it = new ParsedExternalItem();
            it.itemCode = id;
            it.name = row.path("name").asText(id).trim();
            String rawCat = row.path("category").asText("consumable").trim();
            it.category = VALID_CATEGORIES.contains(rawCat) ? rawCat : "consumable";
            String slot = row.path("slot").asText("").trim();
            if (!slot.isEmpty()) {
                it.subCategory = slotNames.getOrDefault(slot, slot);
            } else if ("consumable".equals(it.category)) {
                it.subCategory = "可使用道具";
            } else if ("key_item".equals(it.category)) {
                it.subCategory = "剧情关键道具";
            }
            it.description = row.has("description") ? row.path("description").asText("") : "";
            it.flavorText = row.path("flavor_text").asText("");
            if (row.has("sell_gold")) {
                it.priceGold = row.path("sell_gold").asInt();
            }

            // 组装只读数值标签摘要
            List<String> tags = new ArrayList<>();
            if (row.path("stats").isObject()) {
                List<String> st = new ArrayList<>();
                row.path("stats").fields().forEachRemaining(e -> {
                    int v = e.getValue().asInt(0);
                    if (v != 0) st.add(e.getKey().toUpperCase(Locale.ROOT) + (v > 0 ? "+" + v : v));
                });
                if (!st.isEmpty()) tags.add(String.join(" ", st));
            }
            if (row.path("effect").isObject()) {
                String efType = row.path("effect").path("type").asText("");
                int efVal = row.path("effect").path("value").asInt(0);
                if (!efType.isEmpty()) {
                    tags.add("效果: " + EFFECT_LABELS.getOrDefault(efType, efType) + " +" + efVal);
                }
            }
            String setId = row.path("set_id").asText("");
            if (!setId.isEmpty()) {
                tags.add("套装: " + setNames.getOrDefault(setId, setId));
            }
            if (row.has("sell_gold") && row.path("sell_gold").asInt(0) > 0) {
                tags.add("出售: " + row.path("sell_gold").asInt() + "G");
            }
            String craftTo = row.path("craft_result_id").asText("");
            int craftCnt = row.path("craft_requires_count").asInt(0);
            if (!craftTo.isEmpty() && craftCnt > 0) {
                int craftGold = row.path("craft_cost_gold").asInt(0);
                tags.add("合成: " + craftCnt + "件+" + craftGold + "G → " + idToName.getOrDefault(craftTo, craftTo));
            }
            if (row.has("consume_on_use") && !row.path("consume_on_use").asBoolean(true)) {
                tags.add("永久持有(使用不消耗)");
            }
            ShopProductInfo shop = shopProducts.get(id);
            if (shop != null) {
                tags.add("补给铺: " + shop.priceGold + "G (限购" + shop.stockPerDay + "/日)");
                it.shopFlavorText = shop.flavorText;
                it.shopSourceFile = shop.filePath;
            }
            it.statsSummary = String.join(" · ", tags);
            it.iconPath = resolveAssetImage(baseDir, "icons/items/" + id + ".png");
            it.sourceFile = file.toAbsolutePath().normalize().toString();
            it.sourceMetaJson = buildMetaJson("json", root.isArray() ? "$root" : "items", "id", id,
                    "name", row.has("description") ? "description" : "", "flavor_text");
            out.add(it);
        }
        return out;
    }

    private List<ParsedExternalItem> parseCollectiblesJson(Path file, Path baseDir) throws IOException {
        JsonNode root = MAPPER.readTree(stripBom(Files.readString(file, StandardCharsets.UTF_8)));
        JsonNode arr = root.isArray() ? root : root.path("collectibles");
        if (!arr.isArray()) return Collections.emptyList();
        List<ParsedExternalItem> out = new ArrayList<>();
        for (JsonNode row : arr) {
            String id = row.path("id").asText("").trim();
            if (id.isEmpty()) continue;
            ParsedExternalItem it = new ParsedExternalItem();
            it.itemCode = id;
            it.name = row.path("name").asText(id).trim();
            it.category = "collectible";
            it.subCategory = "拾遗 · " + row.path("category").asText("藏品");
            it.description = row.path("description").asText("");
            it.flavorText = row.path("flavor_text").asText("");
            it.statsSummary = "勇者笔记 · 旅途拾遗藏品（分类：" + row.path("category").asText("藏品") + "）";
            it.iconPath = resolveAssetImage(baseDir, "icons/collectibles/" + id + ".png");
            it.illustrationPath = resolveAssetImage(baseDir, "collectibles/" + id + ".png");
            it.sourceFile = file.toAbsolutePath().normalize().toString();
            it.sourceMetaJson = buildMetaJson("json", root.isArray() ? "$root" : "collectibles", "id", id,
                    "name", "description", "flavor_text");
            out.add(it);
        }
        return out;
    }

    private List<ParsedExternalItem> parseFakeShopJson(Path file) throws IOException {
        JsonNode root = MAPPER.readTree(stripBom(Files.readString(file, StandardCharsets.UTF_8)));
        JsonNode arr = root.isArray() ? root : root.path("items");
        if (!arr.isArray()) return Collections.emptyList();
        List<ParsedExternalItem> out = new ArrayList<>();
        for (JsonNode row : arr) {
            String id = row.path("id").asText("").trim();
            if (id.isEmpty()) continue;
            ParsedExternalItem it = new ParsedExternalItem();
            it.itemCode = id;
            it.name = row.path("name").asText(id).trim();
            it.category = "stamp";
            it.subCategory = "商城特权商品";
            it.description = row.path("desc").asText("");
            it.flavorText = row.path("flavor_text").asText("");
            it.priceGold = row.path("price_cny").asInt(0);
            it.statsSummary = "展示标价: ¥" + row.path("price_cny").asInt(0)
                    + " · 效果类型: " + row.path("effect_type").asText("")
                    + (row.path("permanent").asBoolean(false) ? " · 永久特权" : "");
            it.sourceFile = file.toAbsolutePath().normalize().toString();
            it.sourceMetaJson = buildMetaJson("json", root.isArray() ? "$root" : "items", "id", id,
                    "name", "desc", row.has("flavor_text") ? "flavor_text" : "");
            out.add(it);
        }
        return out;
    }

    private List<ParsedExternalItem> parseMinigameStampsJson(Path file) throws IOException {
        JsonNode root = MAPPER.readTree(stripBom(Files.readString(file, StandardCharsets.UTF_8)));
        String fn = file.getFileName().toString().toLowerCase(Locale.ROOT);
        String gameLabel = fn.contains("sokoban") ? "推箱子纪念章"
                : fn.contains("roadrash") ? "摩托竞速徽章"
                : fn.contains("magictower") ? "魔塔纪念章"
                : fn.contains("breakout") ? "打砖块纪念章"
                : fn.contains("bridge") ? "桥头突围纪念章"
                : "小游戏纪念章";

        List<ParsedExternalItem> out = new ArrayList<>();
        // 单对象结构（如 minigame_magictower.json）
        if (root.isObject() && root.has("first_clear_collectible")) {
            String stampId = root.path("first_clear_collectible").asText("").trim();
            if (!stampId.isEmpty()) {
                ParsedExternalItem it = new ParsedExternalItem();
                it.itemCode = stampId;
                it.name = root.has("name") ? root.path("name").asText("魔塔") : "魔塔";
                it.category = "stamp";
                it.subCategory = gameLabel;
                it.description = root.path("description").asText("");
                it.flavorText = root.path("flavor_text").asText("");
                it.priceGold = root.path("first_clear_gold").asInt(0);
                it.statsSummary = gameLabel + " · 首通奖励: " + it.priceGold + "G · 关卡ID: " + root.path("clear_id").asText("");
                it.sourceFile = file.toAbsolutePath().normalize().toString();
                it.sourceMetaJson = buildMetaJson("json", "$single", "first_clear_collectible", stampId,
                        root.has("name") ? "name" : "", root.has("description") ? "description" : "",
                        root.has("flavor_text") ? "flavor_text" : "");
                out.add(it);
            }
            return out;
        }

        String arrayKey = "$root";
        JsonNode arr = root;
        if (root.isObject()) {
            for (String candidate : List.of("stages", "tracks", "levels", "items")) {
                if (root.path(candidate).isArray()) {
                    arrayKey = candidate;
                    arr = root.path(candidate);
                    break;
                }
            }
        }
        if (!arr.isArray()) return out;

        for (JsonNode row : arr) {
            String stampId = row.path("first_clear_collectible").asText("").trim();
            if (stampId.isEmpty()) continue;
            ParsedExternalItem it = new ParsedExternalItem();
            it.itemCode = stampId;
            it.name = row.path("name").asText(stampId).trim();
            it.category = "stamp";
            it.subCategory = gameLabel;
            it.description = row.path("description").asText("");
            it.flavorText = row.path("flavor_text").asText("");
            it.priceGold = row.path("first_clear_gold").asInt(0);
            it.statsSummary = gameLabel + " · 首通奖励: " + it.priceGold + "G · 关联关卡: " + row.path("id").asText("");
            it.sourceFile = file.toAbsolutePath().normalize().toString();
            it.sourceMetaJson = buildMetaJson("json", arrayKey, "first_clear_collectible", stampId,
                    "name", row.has("description") ? "description" : "",
                    row.has("flavor_text") ? "flavor_text" : "");
            out.add(it);
        }
        return out;
    }

    private List<ParsedExternalItem> parseGenericJsonItems(Path file, Path baseDir) throws IOException {
        JsonNode root = MAPPER.readTree(stripBom(Files.readString(file, StandardCharsets.UTF_8)));
        String arrayKey = "$root";
        JsonNode arr = root;
        if (root.isObject()) {
            for (String k : List.of("items", "collectibles", "weapons", "armors", "data", "rows", "records", "products")) {
                if (root.path(k).isArray()) {
                    arrayKey = k;
                    arr = root.path(k);
                    break;
                }
            }
        }
        if (!arr.isArray() || arr.isEmpty() || !arr.get(0).isObject()) return Collections.emptyList();
        JsonNode sample = arr.get(0);
        // 排除剧情事件表（含 lines / script / epilogue_lines）
        if (sample.has("lines") || sample.has("script") || sample.has("epilogue_lines")) {
            return Collections.emptyList();
        }
        String keyField = firstPresentField(sample, List.of("id", "item_id", "code", "itemCode", "key"));
        String nameField = firstPresentField(sample, List.of("name", "title", "itemName", "label"));
        if (keyField.isEmpty() || (nameField.isEmpty() && !sample.has("flavor_text") && !sample.has("desc"))) {
            return Collections.emptyList();
        }
        String descField = firstPresentField(sample, List.of("description", "desc", "summary", "effect_desc"));
        String flavorField = firstPresentField(sample, List.of("flavor_text", "flavorText", "lore", "quote"));

        List<ParsedExternalItem> out = new ArrayList<>();
        for (JsonNode row : arr) {
            String code = row.path(keyField).asText("").trim();
            if (code.isEmpty()) continue;
            ParsedExternalItem it = new ParsedExternalItem();
            it.itemCode = code;
            it.name = nameField.isEmpty() ? code : row.path(nameField).asText(code).trim();
            String rawCat = row.path("category").asText("").trim();
            it.category = VALID_CATEGORIES.contains(rawCat) ? rawCat : "consumable";
            it.subCategory = row.path("slot").asText(rawCat);
            it.description = descField.isEmpty() ? "" : row.path(descField).asText("");
            it.flavorText = flavorField.isEmpty() ? "" : row.path(flavorField).asText("");
            if (row.has("price_gold")) it.priceGold = row.path("price_gold").asInt();
            else if (row.has("price")) it.priceGold = row.path("price").asInt();
            else if (row.has("sell_gold")) it.priceGold = row.path("sell_gold").asInt();
            it.iconPath = resolveAssetImage(baseDir, "icons/items/" + code + ".png");
            it.sourceFile = file.toAbsolutePath().normalize().toString();
            it.sourceMetaJson = buildMetaJson("json", arrayKey, keyField, code,
                    nameField.isEmpty() ? "name" : nameField, descField, flavorField);
            out.add(it);
        }
        return out;
    }

    private List<ParsedExternalItem> parseGenericCsvItems(Path file) throws IOException {
        String text = stripBom(Files.readString(file, StandardCharsets.UTF_8));
        List<List<String>> rows = parseCsvRows(text);
        if (rows.size() < 2) return Collections.emptyList();
        List<String> headers = rows.get(0).stream().map(String::trim).toList();

        int codeIdx = findCsvCol(headers, List.of("id", "item_id", "item_code", "code", "编码", "道具id", "道具编码"));
        int nameIdx = findCsvCol(headers, List.of("name", "item_name", "名称", "道具名", "道具定名", "定名"));
        if (codeIdx < 0 || nameIdx < 0) return Collections.emptyList();
        int catIdx = findCsvCol(headers, List.of("category", "type", "分类", "大类", "类型"));
        int subIdx = findCsvCol(headers, List.of("sub_category", "slot", "子分类", "部位", "槽位"));
        int descIdx = findCsvCol(headers, List.of("description", "desc", "说明", "道具说明", "功能说明", "描述"));
        int flavorIdx = findCsvCol(headers, List.of("flavor_text", "lore", "风味寄语", "寄语", "剧情说明", "风味文案"));
        int priceIdx = findCsvCol(headers, List.of("price_gold", "sell_gold", "price", "价格", "售价"));

        List<ParsedExternalItem> out = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> cols = rows.get(r);
            String code = csvCell(cols, codeIdx).trim();
            if (code.isEmpty()) continue;
            ParsedExternalItem it = new ParsedExternalItem();
            it.itemCode = code;
            it.name = csvCell(cols, nameIdx).trim();
            if (it.name.isEmpty()) it.name = code;
            String rawCat = normalizeCategoryAlias(csvCell(cols, catIdx));
            it.category = rawCat;
            it.subCategory = csvCell(cols, subIdx).trim();
            it.description = csvCell(cols, descIdx);
            it.flavorText = csvCell(cols, flavorIdx);
            String pr = csvCell(cols, priceIdx).trim();
            if (!pr.isEmpty()) {
                try { it.priceGold = Integer.parseInt(pr); } catch (NumberFormatException ignored) {}
            }
            it.sourceFile = file.toAbsolutePath().normalize().toString();
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("format", "csv");
            meta.put("codeCol", codeIdx);
            meta.put("nameCol", nameIdx);
            meta.put("descCol", descIdx);
            meta.put("flavorCol", flavorIdx);
            meta.put("matchValue", code);
            it.sourceMetaJson = MAPPER.writeValueAsString(meta);
            out.add(it);
        }
        return out;
    }

    // =========================================================================
    // 原位无损写回（保留原文件缩进、行尾、内联数组及全部程序数值字段）
    // =========================================================================

    private boolean writeBackToDisk(GameItem item) throws IOException {
        Path file = Path.of(item.getSourceFile().trim()).toAbsolutePath().normalize();
        Assert.isTrue(Files.isRegularFile(file), "绑定的外部文件不存在: " + file);

        JsonNode meta = StringUtils.hasText(item.getSourceMetaJson())
                ? MAPPER.readTree(item.getSourceMetaJson())
                : MAPPER.createObjectNode();
        String format = meta.path("format").asText("json");
        boolean changedMain;
        if ("csv".equalsIgnoreCase(format)) {
            changedMain = writeBackCsv(file, item, meta);
        } else {
            changedMain = writeBackJson(file, item, meta);
        }

        boolean changedShop = false;
        if (StringUtils.hasText(item.getShopSourceFile())) {
            Path shopFile = Path.of(item.getShopSourceFile().trim()).toAbsolutePath().normalize();
            if (Files.isRegularFile(shopFile)) {
                changedShop = writeBackTravelShopFlavor(shopFile, item.getItemCode(),
                        item.getShopFlavorText() == null ? "" : item.getShopFlavorText());
            }
        }
        return changedMain || changedShop;
    }

    private boolean writeBackJson(Path file, GameItem item, JsonNode meta) throws IOException {
        String rawBytesText = Files.readString(file, StandardCharsets.UTF_8);
        boolean hadBom = rawBytesText.startsWith("\uFEFF");
        String source = stripBom(rawBytesText);

        JsonNode before = MAPPER.readTree(source);
        JsonNode after = before.deepCopy();

        String arrayKey = meta.path("arrayKey").asText("items");
        String keyField = meta.path("keyField").asText("id");
        String matchVal = meta.path("matchValue").asText(item.getItemCode());
        String nameField = meta.path("nameField").asText("name");
        String descField = meta.path("descField").asText("");
        String flavorField = meta.path("flavorField").asText("flavor_text");

        ObjectNode targetObj = locateTargetObject(after, arrayKey, keyField, matchVal);
        Assert.notNull(targetObj, "未在外部文件中找到条目 " + matchVal);

        if (!nameField.isEmpty()) {
            targetObj.put(nameField, item.getName());
        } else if ("$single".equals(arrayKey) && !"魔塔".equals(item.getName())) {
            targetObj.put("name", item.getName());
        }

        String descVal = item.getDescription() == null ? "" : item.getDescription();
        if (!descField.isEmpty()) {
            if (targetObj.has(descField) || !descVal.isEmpty()) {
                targetObj.put(descField, descVal);
            }
        } else if (!descVal.isEmpty()) {
            targetObj.put("description", descVal);
        }

        String flavorVal = item.getFlavorText() == null ? "" : item.getFlavorText();
        if (!flavorField.isEmpty()) {
            if (targetObj.has(flavorField) || !flavorVal.isEmpty()) {
                targetObj.put(flavorField, flavorVal);
            }
        } else if (!flavorVal.isEmpty()) {
            targetObj.put("flavor_text", flavorVal);
        }

        if (before.equals(after)) {
            return false;
        }

        ensureBackupOnce(file);
        String patched = JsonSourceEditor.render(MAPPER, source, before, after);
        atomicWriteString(file, hadBom ? "\uFEFF" + patched : patched);
        return true;
    }

    private boolean writeBackTravelShopFlavor(Path shopFile, String itemCode, String shopFlavor) throws IOException {
        String rawBytesText = Files.readString(shopFile, StandardCharsets.UTF_8);
        boolean hadBom = rawBytesText.startsWith("\uFEFF");
        String source = stripBom(rawBytesText);

        JsonNode before = MAPPER.readTree(source);
        JsonNode after = before.deepCopy();
        JsonNode products = after.path("products");
        if (!products.isArray()) return false;

        boolean found = false;
        for (JsonNode p : products) {
            if (p.isObject() && itemCode.equals(p.path("item_id").asText(""))) {
                ((ObjectNode) p).put("flavor_text", shopFlavor);
                found = true;
            }
        }
        if (!found || before.equals(after)) return false;

        ensureBackupOnce(shopFile);
        String patched = JsonSourceEditor.render(MAPPER, source, before, after);
        atomicWriteString(shopFile, hadBom ? "\uFEFF" + patched : patched);
        return true;
    }

    private boolean writeBackCsv(Path file, GameItem item, JsonNode meta) throws IOException {
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        boolean hadBom = raw.startsWith("\uFEFF");
        String lineSep = raw.contains("\r\n") ? "\r\n" : "\n";
        List<List<String>> rows = parseCsvRows(stripBom(raw));
        if (rows.size() < 2) return false;

        // 写回前按当前表头重新核验列下标，防止外部调整列顺序后误覆写数值列
        List<String> headers = rows.get(0).stream().map(String::trim).toList();
        int codeCol = findCsvCol(headers, List.of("id", "item_id", "item_code", "code", "编码", "道具id", "道具编码"));
        int nameCol = findCsvCol(headers, List.of("name", "item_name", "名称", "道具名", "道具定名", "定名"));
        Assert.isTrue(codeCol >= 0 && nameCol >= 0, "CSV 表头缺少编码或名称列，已拒绝写回以保护原文件");
        int descCol = findCsvCol(headers, List.of("description", "desc", "说明", "道具说明", "功能说明", "描述"));
        int flavorCol = findCsvCol(headers, List.of("flavor_text", "lore", "风味寄语", "寄语", "剧情说明", "风味文案"));
        String matchVal = meta.path("matchValue").asText(item.getItemCode());

        int matched = 0;
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = new ArrayList<>(rows.get(r));
            if (matchVal.equals(csvCell(row, codeCol).trim())) {
                setCsvCell(row, nameCol, item.getName());
                if (descCol >= 0) setCsvCell(row, descCol, item.getDescription() == null ? "" : item.getDescription());
                if (flavorCol >= 0) setCsvCell(row, flavorCol, item.getFlavorText() == null ? "" : item.getFlavorText());
                rows.set(r, row);
                matched++;
            }
        }
        Assert.isTrue(matched == 1, "CSV 中匹配到 " + matched + " 条编码 " + matchVal + "（要求唯一），已拒绝写回");

        String rendered = rows.stream()
                .map(cols -> cols.stream().map(this::escapeCsvCell).collect(Collectors.joining(",")))
                .collect(Collectors.joining(lineSep)) + (raw.endsWith("\n") ? lineSep : "");
        if (stripBom(raw).equals(rendered)) return false;

        ensureBackupOnce(file);
        atomicWriteString(file, hadBom ? "\uFEFF" + rendered : rendered);
        return true;
    }

    private void atomicWriteString(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp." + UUID.randomUUID());
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private void appendNewItemToBoundJson(GameItem draft) throws IOException {
        Assert.isTrue(!"stamp".equals(draft.getCategory()), "纪念印章/商城特权暂不支持追加写入 items.json");
        String dataDir = detectBoundDataDir(draft.getProjectId());
        Assert.hasText(dataDir, "当前项目未绑定游戏数据目录，无法追加到外部文件");
        Path dir = Path.of(dataDir);
        boolean isCollectible = "collectible".equals(draft.getCategory());
        Path targetFile = dir.resolve(isCollectible ? "collectibles.json" : "items.json");
        Assert.isTrue(Files.isRegularFile(targetFile), "目标外部文件不存在: " + targetFile);

        String raw = Files.readString(targetFile, StandardCharsets.UTF_8);
        boolean hadBom = raw.startsWith("\uFEFF");
        String source = stripBom(raw);
        JsonNode before = MAPPER.readTree(source);
        JsonNode after = before.deepCopy();

        String arrayKey = isCollectible
                ? (after.isArray() ? "$root" : "collectibles")
                : (after.isArray() ? "$root" : "items");
        JsonNode container = "$root".equals(arrayKey) ? after : after.path(arrayKey);
        Assert.isTrue(container.isArray(), "外部道具表数组结构异常: " + targetFile);
        ArrayNode arr = (ArrayNode) container;
        for (JsonNode existing : arr) {
            Assert.isTrue(!draft.getItemCode().equals(existing.path("id").asText("")),
                    "外部文件中已存在相同编码: " + draft.getItemCode());
        }

        ObjectNode node = MAPPER.createObjectNode();
        node.put("id", draft.getItemCode());
        node.put("name", draft.getName());
        if (isCollectible) {
            String sub = StringUtils.hasText(draft.getSubCategory())
                    ? draft.getSubCategory().replace("拾遗 · ", "").trim() : "小物";
            node.put("category", sub.isEmpty() ? "小物" : sub);
            node.put("description", draft.getDescription() == null ? "" : draft.getDescription());
            node.put("flavor_text", draft.getFlavorText() == null ? "" : draft.getFlavorText());
        } else {
            String cat = "equipment".equals(draft.getCategory()) ? "equipment"
                    : "key_item".equals(draft.getCategory()) ? "key_item" : "consumable";
            node.put("category", cat);
            if ("key_item".equals(cat)) {
                node.put("consume_on_use", false);
            } else if ("equipment".equals(cat)) {
                node.put("slot", "weapon");
                ObjectNode st = node.putObject("stats");
                st.put("str", 0);
                st.put("int", 0);
                st.put("spd", 0);
                st.put("luk", 0);
                node.put("sell_gold", draft.getPriceGold() == null ? 10 : draft.getPriceGold());
                node.put("craft_requires_count", 0);
                node.put("craft_cost_gold", 0);
                node.put("craft_result_id", "");
            } else {
                ObjectNode ef = node.putObject("effect");
                ef.put("type", "add_exp");
                ef.put("value", 10);
                node.put("sell_gold", draft.getPriceGold() == null ? 5 : draft.getPriceGold());
            }
            if (StringUtils.hasText(draft.getDescription())) {
                node.put("description", draft.getDescription());
            }
            node.put("flavor_text", draft.getFlavorText() == null ? "" : draft.getFlavorText());
        }
        arr.add(node);

        ensureBackupOnce(targetFile);
        String patched = JsonSourceEditor.render(MAPPER, source, before, after);
        Files.writeString(targetFile, hadBom ? "\uFEFF" + patched : patched, StandardCharsets.UTF_8);

        draft.setSourceFile(targetFile.toAbsolutePath().normalize().toString());
        draft.setSourceMetaJson(buildMetaJson("json", arrayKey, "id", draft.getItemCode(),
                "name", isCollectible || StringUtils.hasText(draft.getDescription()) ? "description" : "", "flavor_text"));
        draft.setAutoWriteback(1);
        draft.setLastSyncStatus("SYNCED");
        draft.setLastSyncMessage("已新建并同步写入 " + targetFile.getFileName());
    }

    private ObjectNode locateTargetObject(JsonNode root, String arrayKey, String keyField, String matchVal) {
        if ("$single".equals(arrayKey)) {
            return root.isObject() ? (ObjectNode) root : null;
        }
        JsonNode arr = "$root".equals(arrayKey) ? root : root.path(arrayKey);
        if (!arr.isArray()) return null;
        for (JsonNode row : arr) {
            if (row.isObject() && matchVal.equals(row.path(keyField).asText(""))) {
                return (ObjectNode) row;
            }
        }
        return null;
    }

    private void ensureBackupOnce(Path file) throws IOException {
        Path bak = file.resolveSibling(file.getFileName().toString() + ".bak");
        if (!Files.exists(bak)) {
            Files.copy(file, bak, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // =========================================================================
    // 校验与辅助方法
    // =========================================================================

    private void normalizeAndValidate(GameItem item) {
        Assert.notNull(item.getProjectId(), "缺少所属项目ID");
        Assert.hasText(item.getItemCode(), "请输入道具编码 (ID)");
        Assert.hasText(item.getName(), "请输入道具定名");

        item.setItemCode(item.getItemCode().trim());
        item.setName(item.getName().trim());
        Assert.isTrue(item.getItemCode().length() <= 100, "道具编码不能超过 100 个字符");
        Assert.isTrue(item.getName().length() <= 120, "道具定名不能超过 120 个字符");

        String cat = StringUtils.hasText(item.getCategory()) ? item.getCategory().trim() : "consumable";
        item.setCategory(VALID_CATEGORIES.contains(cat) ? cat : "consumable");

        item.setAliases(item.getAliases() == null ? "" : item.getAliases().trim());
        item.setSubCategory(item.getSubCategory() == null ? "" : item.getSubCategory().trim());
        item.setDescription(item.getDescription() == null ? "" : item.getDescription());
        item.setFlavorText(item.getFlavorText() == null ? "" : item.getFlavorText());
        item.setShopFlavorText(item.getShopFlavorText() == null ? "" : item.getShopFlavorText());
        item.setNoteTags(item.getNoteTags() == null ? "" : item.getNoteTags());

        Assert.isTrue(item.getAliases().length() <= 255, "别称长度不能超过 255 个字符");
        Assert.isTrue(item.getSubCategory().length() <= 60, "子分类长度不能超过 60 个字符");
        Assert.isTrue(item.getDescription().length() <= 5000, "功能说明长度不能超过 5000 个字符");
        Assert.isTrue(item.getFlavorText().length() <= 5000, "风味寄语长度不能超过 5000 个字符");
        Assert.isTrue(item.getShopFlavorText().length() <= 2000, "商店寄语长度不能超过 2000 个字符");
        Assert.isTrue(item.getNoteTags().length() <= 5000, "策划备注长度不能超过 5000 个字符");

        boolean dupCode = itemMapper.exists(new LambdaQueryWrapper<GameItem>()
                .eq(GameItem::getProjectId, item.getProjectId())
                .eq(GameItem::getItemCode, item.getItemCode())
                .ne(item.getId() != null, GameItem::getId, item.getId()));
        Assert.isTrue(!dupCode, "当前项目已存在相同的道具编码: " + item.getItemCode());
    }

    private void applyIconUploadInMemory(GameItem draft, GameItem existing) {
        String upload = draft.getIconUpload();
        if (upload == null) {
            if (existing != null) {
                draft.setIconImage(existing.getIconImage());
                draft.setIconVersion(existing.getIconVersion());
            }
            return;
        }
        if (upload.isEmpty() || "__CLEAR__".equals(upload)) {
            draft.setIconImage(null);
            draft.setIconVersion(null);
            return;
        }
        byte[] bytes = CharacterImageService.decode(upload, true);
        draft.setIconImage(bytes);
        draft.setIconVersion(UUID.randomUUID().toString());
    }

    private void decorateFlags(GameItem item) {
        if (item == null) return;
        item.setHasCustomIcon(StringUtils.hasText(item.getIconVersion()));
        try {
            item.setHasFileIcon(StringUtils.hasText(item.getIconPath()) && Files.isRegularFile(Path.of(item.getIconPath())));
        } catch (Exception ignored) {
            item.setHasFileIcon(false);
        }
        try {
            item.setHasIllustration(StringUtils.hasText(item.getIllustrationPath())
                    && Files.isRegularFile(Path.of(item.getIllustrationPath())));
        } catch (Exception ignored) {
            item.setHasIllustration(false);
        }
    }

    private String resolveAssetImage(Path dataDir, String relUnderAssets) {
        if (dataDir == null) return "";
        for (Path candidate : List.of(
                dataDir.resolve("../assets/" + relUnderAssets),
                dataDir.resolve("assets/" + relUnderAssets)
        )) {
            Path norm = candidate.toAbsolutePath().normalize();
            if (Files.isRegularFile(norm)) return norm.toString();
        }
        return "";
    }

    private String buildMetaJson(String format, String arrayKey, String keyField, String matchValue,
                                 String nameField, String descField, String flavorField) {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("format", format);
            m.put("arrayKey", arrayKey);
            m.put("keyField", keyField);
            m.put("matchValue", matchValue);
            m.put("nameField", nameField);
            m.put("descField", descField);
            m.put("flavorField", flavorField);
            return MAPPER.writeValueAsString(m);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static String firstPresentField(JsonNode obj, List<String> candidates) {
        for (String c : candidates) {
            if (obj.has(c)) return c;
        }
        return "";
    }

    private static String stripBom(String s) {
        return s != null && s.startsWith("\uFEFF") ? s.substring(1) : (s == null ? "" : s);
    }

    private static String clipSnippet(String text, String term) {
        int idx = text.indexOf(term);
        if (idx < 0 || text.length() <= 54) return text;
        int start = Math.max(0, idx - 18);
        int end = Math.min(text.length(), idx + term.length() + 26);
        return (start > 0 ? "…" : "") + text.substring(start, end) + (end < text.length() ? "…" : "");
    }

    private static String normalizeCategoryAlias(String raw) {
        if (raw == null) return "consumable";
        String t = raw.trim().toLowerCase(Locale.ROOT);
        if (VALID_CATEGORIES.contains(t)) return t;
        if (t.contains("equip") || t.contains("weapon") || t.contains("armor")
                || t.contains("装") || t.contains("武") || t.contains("防") || t.contains("饰")) return "equipment";
        if (t.contains("key") || t.contains("重要") || t.contains("关键") || t.contains("剧情")) return "key_item";
        if (t.contains("collect") || t.contains("拾遗") || t.contains("藏品") || t.contains("收集")) return "collectible";
        if (t.contains("stamp") || t.contains("印章") || t.contains("徽章") || t.contains("商店")) return "stamp";
        return "consumable";
    }

    private static int findCsvCol(List<String> headers, List<String> aliases) {
        for (int i = 0; i < headers.size(); i++) {
            String h = headers.get(i).trim().toLowerCase(Locale.ROOT);
            for (String a : aliases) {
                if (h.equals(a.toLowerCase(Locale.ROOT))) return i;
            }
        }
        return -1;
    }

    private static String csvCell(List<String> cols, int idx) {
        return idx >= 0 && idx < cols.size() ? cols.get(idx) : "";
    }

    private static void setCsvCell(List<String> cols, int idx, String val) {
        while (cols.size() <= idx) cols.add("");
        cols.set(idx, val == null ? "" : val);
    }

    private String escapeCsvCell(String val) {
        String s = val == null ? "" : val;
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private List<List<String>> parseCsvRows(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> curRow = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cell.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    curRow.add(cell.toString());
                    cell.setLength(0);
                } else if (ch == '\r') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                    curRow.add(cell.toString());
                    cell.setLength(0);
                    if (curRow.size() > 1 || !curRow.get(0).isEmpty()) rows.add(curRow);
                    curRow = new ArrayList<>();
                } else if (ch == '\n') {
                    curRow.add(cell.toString());
                    cell.setLength(0);
                    if (curRow.size() > 1 || !curRow.get(0).isEmpty()) rows.add(curRow);
                    curRow = new ArrayList<>();
                } else {
                    cell.append(ch);
                }
            }
        }
        if (cell.length() > 0 || !curRow.isEmpty()) {
            curRow.add(cell.toString());
            if (curRow.size() > 1 || !curRow.get(0).isEmpty()) rows.add(curRow);
        }
        return rows;
    }
}
