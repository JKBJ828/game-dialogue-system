package com.dialogue.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dialogue.entity.DialogueChapter;
import com.dialogue.entity.DialogueEdge;
import com.dialogue.entity.DialogueNode;
import com.dialogue.entity.ExtChapterBinding;
import com.dialogue.entity.ExtDataSource;
import com.dialogue.mapper.DialogueChapterMapper;
import com.dialogue.mapper.DialogueEdgeMapper;
import com.dialogue.mapper.DialogueNodeMapper;
import com.dialogue.mapper.ExtChapterBindingMapper;
import com.dialogue.mapper.ExtDataSourceMapper;
import com.dialogue.mapper.ProjectMapper;
import com.dialogue.vo.GraphVO;
import com.dialogue.vo.IntegrityReportVO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 外部游戏 JSON 数据源导入、自定义分类/表头映射与校验后无损写回服务。
 * 独立于原有毕设核心表，不破坏原有章节和回归测试。
 */
@Service
@RequiredArgsConstructor
public class ExternalSyncService {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    private static final Map<String, String> ID_TO_CN = Map.of(
            "hero", "勇者",
            "priest", "牧师",
            "warrior", "重装战士",
            "mage", "魔法师",
            "narrator", "说书人",
            "system", "旁白"
    );

    private static final Map<String, String> CN_TO_ID = Map.ofEntries(
            Map.entry("hero", "hero"), Map.entry("勇者", "hero"),
            Map.entry("priest", "priest"), Map.entry("牧师", "priest"),
            Map.entry("warrior", "warrior"), Map.entry("重装战士", "warrior"), Map.entry("战士", "warrior"),
            Map.entry("mage", "mage"), Map.entry("魔法师", "mage"), Map.entry("法师", "mage"),
            Map.entry("narrator", "narrator"), Map.entry("说书人", "narrator"),
            Map.entry("system", "system"), Map.entry("旁白", "system"), Map.entry("系统", "system"), Map.entry("", "system")
    );

    private static final List<String> KNOWN_STORY_FILES = List.of(
            "day_events.json",
            "night_events.json",
            "tower_events.json",
            "endings.json",
            "narrator_pet_lines.json"
    );

    private final ProjectMapper projectMapper;
    private final DialogueChapterMapper chapterMapper;
    private final DialogueNodeMapper nodeMapper;
    private final DialogueEdgeMapper edgeMapper;
    private final ExtDataSourceMapper sourceMapper;
    private final ExtChapterBindingMapper bindingMapper;
    private final ChapterGraphService chapterGraphService;
    private final IntegrityCheckService integrityCheckService;
    private final GraphWriteService graphWriteService;
    private final GameItemService gameItemService;

    /** 查询项目下全部外部数据源分类与章节绑定 */
    public Map<String, Object> listProjectBindings(Long projectId) {
        List<ExtDataSource> sources = sourceMapper.selectList(
                new LambdaQueryWrapper<ExtDataSource>()
                        .eq(ExtDataSource::getProjectId, projectId)
                        .orderByAsc(ExtDataSource::getId));
        List<Long> sourceIds = sources.stream().map(ExtDataSource::getId).toList();
        List<ExtChapterBinding> bindings = sourceIds.isEmpty()
                ? Collections.emptyList()
                : bindingMapper.selectList(new LambdaQueryWrapper<ExtChapterBinding>()
                        .in(ExtChapterBinding::getSourceId, sourceIds));
        Map<String, Object> result = new LinkedHashMap<>();
        // 兼容旧版本把刚导入的章节也标成已写回的记录。
        for (ExtChapterBinding b : bindings) {
            if ("SYNCED".equals(b.getLastWritebackStatus()) && "已从磁盘导入".equals(b.getLastWritebackMessage())) {
                b.setLastWritebackStatus("IMPORTED");
            }
        }
        result.put("sources", sources);
        result.put("bindings", bindings);
        return result;
    }

    /** 导入单个 JSON/CSV 文件或扫描整个目录中的剧情文件 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importFromPath(Long projectId, String rawPath, String customCategoryName, String presetHint) throws IOException {
        return importFromPath(projectId, rawPath, customCategoryName, presetHint, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importFromPath(Long projectId, String rawPath, String customCategoryName,
                                               String presetHint, boolean includeAll) throws IOException {
        projectMapper.requireForWrite(projectId);
        Assert.hasText(rawPath, "请输入本机 JSON/CSV 文件或目录路径");

        Path path = Path.of(rawPath.trim()).toAbsolutePath().normalize();
        Assert.isTrue(Files.exists(path), "路径不存在: " + path);

        List<Path> targetFiles = new ArrayList<>();
        List<String> ignoredFiles = new ArrayList<>();
        if (Files.isDirectory(path)) {
            for (String known : KNOWN_STORY_FILES) {
                Path candidate = path.resolve(known);
                if (Files.isRegularFile(candidate)) {
                    targetFiles.add(candidate);
                }
            }
            boolean presetsOnly = !includeAll && !targetFiles.isEmpty();
            try (var stream = Files.list(path)) {
                for (Path candidate : stream.filter(p -> Files.isRegularFile(p) && isSupportedExtFile(p)).sorted().toList()) {
                    if (targetFiles.contains(candidate)) continue;
                    if (presetsOnly) ignoredFiles.add(candidate.getFileName().toString());
                    else targetFiles.add(candidate);
                }
            }
            Assert.isTrue(!targetFiles.isEmpty(), "该目录下未找到可导入的 .json 或 .csv 文件");
        } else {
            Assert.isTrue(isSupportedExtFile(path), "仅支持导入 .json 或 .csv 文件");
            targetFiles.add(path);
        }

        // 重复导入不能绕过工作台「重导」的草稿覆盖确认。
        Set<Path> existing = sourceMapper.selectList(new LambdaQueryWrapper<ExtDataSource>()
                .eq(ExtDataSource::getProjectId, projectId)).stream()
                .map(s -> Path.of(s.getFilePath())).collect(Collectors.toSet());
        List<String> skipped = new ArrayList<>();
        List<ExtDataSource> importedSources = new ArrayList<>();
        int totalChapters = 0;
        for (Path file : targetFiles) {
            if (existing.contains(file)) {
                skipped.add(file.getFileName().toString());
                continue;
            }
            String catName = (targetFiles.size() == 1 && StringUtils.hasText(customCategoryName))
                    ? customCategoryName.trim()
                    : defaultCategoryName(file.getFileName().toString());
            ImportFileResult r = importSingleFile(projectId, file, catName, presetHint);
            importedSources.add(r.source());
            totalChapters += r.chapterCount();
        }

        int importedItemCount = 0;
        if (Files.isDirectory(path) && gameItemService != null) {
            try {
                Map<String, Object> itemRes = gameItemService.importFromPath(projectId, path.toString(), true);
                Object totalParsed = itemRes.get("totalParsed");
                if (totalParsed instanceof Number num) {
                    importedItemCount = num.intValue();
                }
            } catch (Exception ignored) {
                // 目录中不含道具表时不阻断剧情导入
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("skippedFiles", skipped);
        summary.put("ignoredFiles", ignoredFiles);
        summary.put("importedFileCount", importedSources.size());
        summary.put("importedChapterCount", totalChapters);
        summary.put("importedItemCount", importedItemCount);
        summary.put("sources", importedSources);
        return summary;
    }

    private ExtDataSource lockSource(Long sourceId) {
        ExtDataSource initial = sourceMapper.selectById(sourceId);
        if (initial == null) return null;
        projectMapper.requireForWrite(initial.getProjectId());
        // 再读一遍锁后的配置，避免覆盖并发保存的开关或映射。
        return sourceMapper.selectOne(new LambdaQueryWrapper<ExtDataSource>()
                .eq(ExtDataSource::getId, sourceId).last("FOR UPDATE"));
    }

    /** 重新从磁盘导入已有数据源 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> reimportSource(Long sourceId) throws IOException {
        ExtDataSource source = lockSource(sourceId);
        Assert.notNull(source, "外部数据源不存在");
        Path file = Path.of(source.getFilePath());
        Assert.isTrue(Files.isRegularFile(file), "原文件不存在: " + file);
        ImportFileResult r = importSingleFile(source.getProjectId(), file, source.getCategoryName(), source.getPresetType());
        return Map.of("source", r.source(), "importedChapterCount", r.chapterCount());
    }

    /** 更新分类名、表头字段映射或自动写回开关 */
    @Transactional
    public ExtDataSource updateSource(Long sourceId, Map<String, Object> body) throws IOException {
        ExtDataSource source = lockSource(sourceId);
        Assert.notNull(source, "外部数据源不存在");
        if (body.containsKey("categoryName") && StringUtils.hasText(String.valueOf(body.get("categoryName")))) {
            source.setCategoryName(String.valueOf(body.get("categoryName")).trim());
        }
        if (body.containsKey("presetType") && StringUtils.hasText(String.valueOf(body.get("presetType")))) {
            source.setPresetType(String.valueOf(body.get("presetType")).trim());
        }
        if (body.containsKey("fieldMappingJson") && body.get("fieldMappingJson") != null) {
            String json = String.valueOf(body.get("fieldMappingJson")).trim();
            JsonNode fields = MAPPER.readTree(json);
            Assert.isTrue(fields != null && fields.isObject(), "字段映射须为 JSON 对象");
            for (JsonNode field : fields) Assert.isTrue(field.isTextual(), "字段映射值须为字符串");
            source.setFieldMappingJson(json);
        }
        if (body.containsKey("autoWriteback") && body.get("autoWriteback") != null) {
            Object v = body.get("autoWriteback");
            boolean enabled = (v instanceof Boolean b) ? b : !"0".equals(String.valueOf(v)) && !"false".equalsIgnoreCase(String.valueOf(v));
            source.setAutoWriteback(enabled ? 1 : 0);
        }
        source.setUpdatedAt(LocalDateTime.now());
        sourceMapper.updateById(source);
        return sourceMapper.selectById(sourceId);
    }

    /** 删除外部数据源绑定（可选是否同时删除其导入章节） */
    @Transactional
    public void deleteSource(Long sourceId, boolean deleteChapters) {
        ExtDataSource source = lockSource(sourceId);
        if (source == null) return;
        List<ExtChapterBinding> bindings = bindingMapper.selectList(
                new LambdaQueryWrapper<ExtChapterBinding>().eq(ExtChapterBinding::getSourceId, sourceId));
        for (ExtChapterBinding b : bindings) {
            bindingMapper.deleteById(b.getId());
            if (deleteChapters && chapterMapper.selectById(b.getChapterId()) != null) {
                graphWriteService.deleteChapter(b.getChapterId());
            }
        }
        sourceMapper.deleteById(sourceId);
    }

    // 同一项目的章节可能共享一个源文件。持锁到事务提交，避免交叉读改写。
    private void lockProjectForChapter(Long chapterId) {
        DialogueChapter chapter = chapterMapper.selectById(chapterId);
        if (chapter != null) projectMapper.requireForWrite(chapter.getProjectId());
    }

    /** 修改章节的引用代码、标题、梗概与自定义表头键值，若开启自动写回则立即同步回原 JSON */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> updateChapterMeta(Long chapterId, Map<String, Object> body) throws IOException {
        lockProjectForChapter(chapterId);
        DialogueChapter chapter = chapterMapper.selectById(chapterId);
        Assert.notNull(chapter, "章节不存在");
        ExtChapterBinding binding = bindingMapper.selectOne(
                new LambdaQueryWrapper<ExtChapterBinding>().eq(ExtChapterBinding::getChapterId, chapterId));
        Assert.notNull(binding, "该章节未绑定外部数据源");

        String oldItemKey = binding.getItemKey();
        if (body.containsKey("itemKey") && StringUtils.hasText(String.valueOf(body.get("itemKey")))) {
            String newKey = String.valueOf(body.get("itemKey")).trim();
            binding.setItemKey(newKey);
            chapter.setChapterCode(newKey.length() > 50 ? newKey.substring(0, 50) : newKey);
        }
        if (body.containsKey("title") && StringUtils.hasText(String.valueOf(body.get("title")))) {
            chapter.setTitle(String.valueOf(body.get("title")).trim());
        }
        if (body.containsKey("summary") && body.get("summary") != null) {
            chapter.setSummary(String.valueOf(body.get("summary")));
        }
        if (body.containsKey("customHeadersJson") && body.get("customHeadersJson") != null) {
            String headersJson = String.valueOf(body.get("customHeadersJson")).trim();
            if (!headersJson.isEmpty()) {
                JsonNode headers = MAPPER.readTree(headersJson);
                Assert.isTrue(headers != null && headers.isObject(), "附加表头须为 JSON 对象");
                binding.setCustomHeadersJson(headersJson);
            }
        }
        chapterMapper.updateById(chapter);
        bindingMapper.updateById(binding);

        ExtDataSource source = sourceMapper.selectById(binding.getSourceId());
        Map<String, Object> wb = null;
        if (source != null && Integer.valueOf(1).equals(source.getAutoWriteback())) {
            wb = writeBackChapterInternal(chapterId, oldItemKey);
        } else {
            binding.setLastWritebackStatus("PAUSED");
            binding.setLastWritebackMessage("已保存在工作台，等待手动写回");
            bindingMapper.updateById(binding);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("chapter", chapterMapper.selectById(chapterId));
        out.put("binding", bindingMapper.selectById(binding.getId()));
        out.put("writeback", wb);
        return out;
    }

    /** 供前端/画布保存后调用：自动写回（仅在 autoWriteback==1 时执行） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> writeBackChapter(Long chapterId, boolean onlyIfAutoEnabled) {
        lockProjectForChapter(chapterId);
        ExtChapterBinding binding = bindingMapper.selectOne(
                new LambdaQueryWrapper<ExtChapterBinding>().eq(ExtChapterBinding::getChapterId, chapterId));
        if (binding == null) {
            return Map.of("bound", false, "status", "UNBOUND", "message", "当前章节未绑定外部文件");
        }
        ExtDataSource source = sourceMapper.selectById(binding.getSourceId());
        if (source == null) {
            return Map.of("bound", false, "status", "UNBOUND", "message", "关联的外部数据源不存在");
        }
        if (onlyIfAutoEnabled && !Integer.valueOf(1).equals(source.getAutoWriteback())) {
            binding.setLastWritebackStatus("PAUSED");
            binding.setLastWritebackMessage("已关闭自动写回，修改仅保存在工作台数据库");
            bindingMapper.updateById(binding);
            return Map.of("bound", true, "status", "PAUSED", "message", binding.getLastWritebackMessage());
        }
        return writeBackChapterInternal(chapterId, binding.getItemKey());
    }

    private Map<String, Object> writeBackChapterInternal(Long chapterId, String lookupKey) {
        ExtChapterBinding binding = bindingMapper.selectOne(
                new LambdaQueryWrapper<ExtChapterBinding>().eq(ExtChapterBinding::getChapterId, chapterId));
        ExtDataSource source = sourceMapper.selectById(binding.getSourceId());
        if (source == null) {
            return Map.of("bound", false, "status", "ERROR", "message", "数据源已删除");
        }

        // 1. 写前结构完整性检查：有断链/缺入口/死节点/环路则拒绝污染原 JSON，仅保留在 MySQL 草稿态
        Assert.notNull(chapterMapper.lockById(chapterId), "章节已删除");
        IntegrityReportVO report = integrityCheckService.checkChapter(chapterId);
        if (!report.isPassed() || !report.getOrphanNodes().isEmpty()) {
            String reason = "结构检查未通过（" + report.getErrorCount() + " 项错误，" + report.getOrphanNodes().size() + " 个孤立节点），已保存在工作台草稿，未覆盖原文件";
            binding.setLastWritebackStatus("DRAFT");
            binding.setLastWritebackMessage(reason);
            bindingMapper.updateById(binding);
            return Map.of("bound", true, "status", "DRAFT", "message", reason, "errorCount", report.getErrorCount());
        }

        Path file = Path.of(source.getFilePath());
        if (!Files.isRegularFile(file)) {
            String reason = "原文件不存在: " + file;
            binding.setLastWritebackStatus("ERROR");
            binding.setLastWritebackMessage(reason);
            bindingMapper.updateById(binding);
            return Map.of("bound", true, "status", "ERROR", "message", reason);
        }

        try {
            GraphVO graph = chapterGraphService.load(chapterId);
            boolean tower = "guaji_tower".equals(source.getPresetType());
            if (!tower && TowerPlan.hasChoices(graph)) throw new TowerPlan.Draft("当前文件格式只支持顺序台词，不能写入选项分支");
            for (DialogueEdge e : graph.getEdges()) {
                if (StringUtils.hasText(e.getConditionExpr())) throw new TowerPlan.Draft("当前游戏预设不支持条件表达式");
            }
            // 2. 首次写回自动保留 .bak 备份
            if (!Integer.valueOf(1).equals(source.getBackupCreated())) {
                Path bak = Path.of(source.getFilePath() + ".bak");
                if (!Files.exists(bak)) {
                    Files.copy(file, bak, StandardCopyOption.COPY_ATTRIBUTES);
                }
                source.setBackupCreated(1);
            }

            Map<String, String> mapping = parseStringMap(source.getFieldMappingJson());
            Map<String, Object> customHeaders = parseObjectMap(binding.getCustomHeadersJson());

            String serialized;
            if ("csv_table".equals(source.getPresetType()) || isCsvFile(file)) {
                serialized = applyCsvWriteBack(file, mapping, lookupKey, binding.getItemKey(), graph, customHeaders);
            } else {
                String raw = Files.readString(file, StandardCharsets.UTF_8);
                String json = stripBom(raw);
                JsonNode original = MAPPER.readTree(json);
                JsonNode rootNode = original.deepCopy();
                boolean arrayRoot = rootNode != null && rootNode.isArray();
                String arrayKey = mapping.getOrDefault("rootArrayKey", "events");
                Assert.isTrue(arrayRoot || rootNode instanceof ObjectNode, "目标 JSON 顶层必须是对象或章节数组");
                ObjectNode rootObj = arrayRoot ? MAPPER.createObjectNode().set(arrayKey, rootNode) : (ObjectNode) rootNode;

                if ("guaji_pet_lines".equals(source.getPresetType())) {
                    applyPetPoolWriteBack(rootObj, mapping, lookupKey, binding.getItemKey(), graph);
                } else {
                    applyEventArrayWriteBack(rootObj, mapping, lookupKey, binding.getItemKey(), graph, customHeaders, tower, binding);
                }
                serialized = raw.substring(0, raw.length() - json.length())
                        + JsonSourceEditor.render(MAPPER, json, original, rootNode);
            }

            // 无变化时不替换文件，避免触发游戏编辑器重新加载。
            if (!serialized.equals(Files.readString(file, StandardCharsets.UTF_8))) {
                Path tmp = Files.createTempFile(file.getParent(), ".lunwen-", ".tmp");
                try {
                    Files.writeString(tmp, serialized, StandardCharsets.UTF_8);
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(tmp);
                }
            }

            LocalDateTime now = LocalDateTime.now();
            source.setLastSyncAt(now);
            source.setUpdatedAt(now);
            sourceMapper.updateById(source);

            binding.setLastWritebackStatus("SYNCED");
            binding.setLastWritebackMessage("已写回 " + file.getFileName());
            binding.setLastWritebackAt(now);
            bindingMapper.updateById(binding);

            return Map.of(
                    "bound", true,
                    "status", "SYNCED",
                    "message", binding.getLastWritebackMessage(),
                    "filePath", source.getFilePath(),
                    "syncedAt", now.toString()
            );
        } catch (TowerPlan.Draft ex) {
            String reason = ex.getMessage() + "，已保留工作台草稿，未覆盖文件";
            binding.setLastWritebackStatus("DRAFT");
            binding.setLastWritebackMessage(reason);
            bindingMapper.updateById(binding);
            return Map.of("bound",true,"status","DRAFT","message",reason);
        } catch (Exception ex) {
            String reason = "写回失败: " + ex.getMessage();
            binding.setLastWritebackStatus("ERROR");
            binding.setLastWritebackMessage(reason.length() > 480 ? reason.substring(0, 480) : reason);
            bindingMapper.updateById(binding);
            return Map.of("bound", true, "status", "ERROR", "message", binding.getLastWritebackMessage());
        }
    }

    // ---------- 导入内部实现 ----------

    private static String stripBom(String text) {
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private record ImportFileResult(ExtDataSource source, int chapterCount) {}

    private ImportFileResult importSingleFile(Long projectId, Path file, String categoryName, String presetHint) throws IOException {
        if (isCsvFile(file) || "csv_table".equalsIgnoreCase(presetHint)) {
            return importSingleCsvFile(projectId, file, categoryName);
        }
        String content = Files.readString(file, StandardCharsets.UTF_8);
        JsonNode root = MAPPER.readTree(stripBom(content));
        boolean arrayRoot = root != null && root.isArray();
        if (arrayRoot) {
            Assert.isTrue(!root.isEmpty(), "JSON 数组不能为空");
            Set<String> codes = new HashSet<>();
            for (JsonNode item : root) {
                Assert.isTrue(item.isObject() && StringUtils.hasText(item.path("id").asText("")),
                        "通用 JSON 数组中的每个章节都需要 id");
                Assert.isTrue(codes.add(item.path("id").asText()), "通用 JSON 章节 id 不能重复");
            }
            root = MAPPER.createObjectNode().set("events", root);
            presetHint = "generic";
        }
        Assert.isTrue(root != null && root.isObject(), "JSON 顶层必须是对象或章节数组: " + file.getFileName());

        String normalizedPath = file.toAbsolutePath().normalize().toString();
        ExtDataSource source = sourceMapper.selectOne(new LambdaQueryWrapper<ExtDataSource>()
                .eq(ExtDataSource::getProjectId, projectId)
                .eq(ExtDataSource::getFilePath, normalizedPath));

        String preset = StringUtils.hasText(presetHint) && !"auto".equalsIgnoreCase(presetHint)
                ? presetHint.trim()
                : detectPreset(file.getFileName().toString(), root);
        Map<String, String> defaultMapping = defaultFieldMapping(preset, root);

        if (source == null) {
            source = new ExtDataSource();
            source.setProjectId(projectId);
            source.setCategoryName(categoryName);
            source.setFilePath(normalizedPath);
            source.setPresetType(preset);
            source.setFieldMappingJson(MAPPER.writeValueAsString(defaultMapping));
            source.setAutoWriteback(1);
            source.setBackupCreated(0);
            source.setLastSyncAt(LocalDateTime.now());
            sourceMapper.insert(source);
        } else {
            source.setLastSyncAt(LocalDateTime.now());
            source.setUpdatedAt(LocalDateTime.now());
            sourceMapper.updateById(source);
        }

        Map<String, String> mapping = parseStringMap(source.getFieldMappingJson());
        if (mapping.isEmpty()) mapping = defaultMapping;

        int count = 0;
        if ("guaji_pet_lines".equals(source.getPresetType())) {
            String poolsKey = mapping.getOrDefault("poolsField", "pools");
            JsonNode pools = root.get(poolsKey);
            if (pools != null && pools.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> fields = pools.fields();
                int order = 1;
                while (fields.hasNext()) {
                    Map.Entry<String, JsonNode> entry = fields.next();
                    if (!entry.getValue().isArray()) continue;
                    String poolKey = entry.getKey();
                    List<String> lines = new ArrayList<>();
                    for (JsonNode item : entry.getValue()) {
                        lines.add(item.asText(""));
                    }
                    upsertLinearChapter(projectId, source.getId(), poolKey, "台词池 · " + poolKey,
                            "来源：" + file.getFileName() + " [" + poolKey + "]", order++,
                            lines.stream().map(t -> new SimpleLine("说书人", t, "")).toList(),
                            Map.of("pool_key", poolKey));
                    count++;
                }
            }
        } else {
            String arrayKey = mapping.getOrDefault("rootArrayKey", "events");
            JsonNode arr = root.get(arrayKey);
            Assert.isTrue(arr != null && arr.isArray(), "未找到数组字段 [" + arrayKey + "] 于 " + file.getFileName());
            String idField = mapping.getOrDefault("idField", "id");
            String titleField = mapping.getOrDefault("titleField", "title");
            String summaryField = mapping.getOrDefault("summaryField", "summary");
            String linesField = mapping.getOrDefault("linesField", "lines");
            String chatField = mapping.getOrDefault("chatField", "chat_messages");
            String scriptField = mapping.getOrDefault("scriptField", "script");

            int order = 1;
            for (JsonNode item : arr) {
                if (!item.isObject()) continue;
                String itemKey = item.path(idField).asText("item_" + order);
                String title = item.path(titleField).asText(itemKey);
                String summary = item.path(summaryField).asText("");
                Map<String, Object> headers = extractHeaders((ObjectNode) item, Set.of(linesField, chatField, scriptField));

                if (item.has(scriptField) && item.get(scriptField).isArray() && !item.get(scriptField).isEmpty()) {
                    upsertTowerScriptChapter(projectId, source.getId(), itemKey, title, summary, order++, item.get(scriptField), headers);
                } else if (item.has(chatField) && item.get(chatField).isArray() && !item.get(chatField).isEmpty()) {
                    List<SimpleLine> lines = new ArrayList<>();
                    for (JsonNode m : item.get(chatField)) {
                        String sp = toChineseSpeaker(m.path("sender").asText("system"));
                        lines.add(new SimpleLine(sp, m.path("text").asText(""), ""));
                    }
                    upsertLinearChapter(projectId, source.getId(), itemKey, title, summary, order++, lines, headers);
                } else {
                    List<SimpleLine> lines = new ArrayList<>();
                    String defaultSpeaker = toChineseSpeaker(item.path("speaker").asText("system"));
                    JsonNode lineArr = item.get(linesField);
                    if (lineArr != null && lineArr.isArray()) {
                        for (JsonNode l : lineArr) {
                            if (l.isTextual()) {
                                lines.add(new SimpleLine(defaultSpeaker, l.asText(), ""));
                            } else if (l.isObject()) {
                                String sp = toChineseSpeaker(l.path("speaker").asText(defaultSpeaker));
                                lines.add(new SimpleLine(sp, l.path("text").asText(""), ""));
                            }
                        }
                    }
                    if (lines.isEmpty()) {
                        lines.add(new SimpleLine(defaultSpeaker, title, ""));
                    }
                    upsertLinearChapter(projectId, source.getId(), itemKey, title, summary, order++, lines, headers);
                }
                count++;
            }
        }
        return new ImportFileResult(source, count);
    }

    private record SimpleLine(String speaker, String text, String remark) {}

    private DialogueChapter findOrCreateBoundChapter(Long projectId, Long sourceId, String itemKey, String title,
                                                     String summary, int sortOrder, Map<String, Object> headers) throws IOException {
        ExtChapterBinding existing = bindingMapper.selectOne(new LambdaQueryWrapper<ExtChapterBinding>()
                .eq(ExtChapterBinding::getSourceId, sourceId)
                .eq(ExtChapterBinding::getItemKey, itemKey));
        DialogueChapter chapter;
        if (existing != null && chapterMapper.selectById(existing.getChapterId()) != null) {
            chapter = chapterMapper.selectById(existing.getChapterId());
            chapter.setTitle(title);
            chapter.setSummary(summary);
            chapter.setSortOrder(sortOrder);
            chapterMapper.updateById(chapter);
            // 清空旧节点和连线后重建
            edgeMapper.delete(new LambdaQueryWrapper<DialogueEdge>().eq(DialogueEdge::getChapterId, chapter.getId()));
            nodeMapper.delete(new LambdaQueryWrapper<DialogueNode>().eq(DialogueNode::getChapterId, chapter.getId()));
            existing.setCustomHeadersJson(MAPPER.writeValueAsString(headers));
            existing.setScriptIndexJson("{}");
            existing.setLastWritebackStatus("IMPORTED");
            existing.setLastWritebackMessage("已从磁盘导入");
            bindingMapper.updateById(existing);
        } else {
            chapter = new DialogueChapter();
            chapter.setProjectId(projectId);
            chapter.setChapterCode(itemKey.length() > 50 ? itemKey.substring(0, 50) : itemKey);
            chapter.setTitle(title);
            chapter.setSummary(summary);
            chapter.setSortOrder(sortOrder);
            chapter.setVersionNo(1);
            chapterMapper.insert(chapter);

            ExtChapterBinding binding = new ExtChapterBinding();
            binding.setChapterId(chapter.getId());
            binding.setSourceId(sourceId);
            binding.setItemKey(itemKey);
            binding.setCustomHeadersJson(MAPPER.writeValueAsString(headers));
            binding.setLastWritebackStatus("IMPORTED");
            binding.setLastWritebackMessage("已从磁盘导入");
            bindingMapper.insert(binding);
        }
        return chapter;
    }

    private void upsertLinearChapter(Long projectId, Long sourceId, String itemKey, String title, String summary,
                                     int sortOrder, List<SimpleLine> lines, Map<String, Object> headers) throws IOException {
        DialogueChapter chapter = findOrCreateBoundChapter(projectId, sourceId, itemKey, title, summary, sortOrder, headers);
        if (lines.size() == 1) {
            lines = List.of(lines.get(0), new SimpleLine("旁白", "", "single_end"));
        }
        List<DialogueNode> created = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            SimpleLine line = lines.get(i);
            DialogueNode n = new DialogueNode();
            n.setChapterId(chapter.getId());
            n.setNodeKey(String.format("N%03d", i + 1));
            n.setNodeType(i == 0 ? "START" : (i == lines.size() - 1 ? "END" : "DIALOGUE"));
            n.setSpeaker(line.speaker());
            n.setEmotion("normal");
            n.setContent(line.text());
            n.setRemark(line.remark());
            n.setPosX(120.0 + i * 260.0);
            n.setPosY(200.0);
            nodeMapper.insert(n);
            created.add(n);
        }
        if (!created.isEmpty()) {
            chapter.setEntryNodeId(created.get(0).getId());
            chapterMapper.updateById(chapter);
        }
        for (int i = 0; i < created.size() - 1; i++) {
            insertEdge(chapter.getId(), created.get(i), created.get(i + 1), "", 1);
        }
    }

    /** 将带 choices 的 AVG script[] 转为可视化分支汇合图 */
    private void upsertTowerScriptChapter(Long projectId, Long sourceId, String itemKey, String title, String summary,
                                          int sortOrder, JsonNode scriptArr, Map<String, Object> headers) throws IOException {
        DialogueChapter chapter = findOrCreateBoundChapter(projectId, sourceId, itemKey, title, summary, sortOrder, headers);
        List<DialogueNode> steps = new ArrayList<>();
        Map<Integer,List<DialogueNode>> tails = new HashMap<>();
        ObjectNode origins = MAPPER.createObjectNode();
        int seq = 1;
        int col = 0;
        Long entryId = null;

        for (int i = 0; i < scriptArr.size(); i++) {
            JsonNode step = scriptArr.get(i);
            boolean isFirst = (i == 0);
            boolean isLast = (i == scriptArr.size() - 1);
            JsonNode choices = step.get("choices");
            boolean hasChoices = choices != null && choices.isArray() && !choices.isEmpty();

            DialogueNode mainNode = new DialogueNode();
            mainNode.setChapterId(chapter.getId());
            mainNode.setNodeKey(String.format("N%03d", seq++));
            mainNode.setNodeType(isFirst ? "START" : (hasChoices ? "BRANCH" : (isLast ? "END" : "DIALOGUE")));
            mainNode.setSpeaker(toChineseSpeaker(step.path("speaker").asText("hero")));
            mainNode.setEmotion("normal");
            mainNode.setContent(step.path("text").asText(""));
            mainNode.setRemark(buildStepRemark(step));
            mainNode.setPosX(120.0 + col * 270.0);
            mainNode.setPosY(220.0);
            nodeMapper.insert(mainNode);
            if (entryId == null) entryId = mainNode.getId();

            steps.add(mainNode);
            origins.put("n"+mainNode.getId(), i);
            col++;

            if (hasChoices) {
                int optCount = choices.size();
                for (int c = 0; c < optCount; c++) {
                    JsonNode ch = choices.get(c);
                    Assert.hasText(ch.path("label").asText(), "试炼塔选项缺少文字");
                    int dest = i+1;
                    if (ch.has("next_step") && !ch.path("next_step").asText().equals("-1")) {
                        JsonNode jump = ch.path("next_step");
                        Assert.isTrue(jump.isNumber() && jump.asDouble() == jump.asInt() && jump.asInt() >= 0
                                && jump.asInt() < scriptArr.size() && jump.asInt() != i, "选项跳转 next_step 无效");
                        dest = jump.asInt();
                    }
                    if (ch.path("reply").asText("").isEmpty() && dest < scriptArr.size()) {
                        // 无回复时直接跳转，等步骤全部创建后再连线。
                        continue;
                    }
                    DialogueNode replyNode = new DialogueNode();
                    replyNode.setChapterId(chapter.getId());
                    replyNode.setNodeKey(String.format("N%03d", seq++));
                    replyNode.setNodeType(dest == scriptArr.size() ? "END" : "DIALOGUE");
                    replyNode.setSpeaker(toChineseSpeaker(ch.path("reply_speaker").asText(step.path("speaker").asText("hero"))));
                    replyNode.setEmotion("normal");
                    replyNode.setContent(ch.path("reply").asText(""));
                    replyNode.setRemark("choice_reply");
                    replyNode.setPosX(120.0 + col * 270.0);
                    replyNode.setPosY(140.0 + c * 150.0);
                    nodeMapper.insert(replyNode);
                    DialogueEdge option = insertEdge(chapter.getId(), mainNode, replyNode, ch.path("label").asText(), c + 1);
                    origins.putArray("e"+option.getId()).add(i).add(c);
                    if (dest < scriptArr.size()) tails.computeIfAbsent(dest,k -> new ArrayList<>()).add(replyNode);
                }
                col++;
            } else if (!isLast) {
                tails.computeIfAbsent(i+1,k -> new ArrayList<>()).add(mainNode);
            }
        }
        for (int i=0;i<steps.size();i++) {
            for (DialogueNode tail : tails.getOrDefault(i,List.of())) insertEdge(chapter.getId(),tail,steps.get(i),"",1);
            JsonNode choices = scriptArr.get(i).path("choices");
            for (int c=0;c<choices.size();c++) {
                JsonNode choice = choices.get(c);
                if (!choice.path("reply").asText("").isEmpty()) continue;
                int dest = choice.path("next_step").asInt(-1);
                if (dest < 0) dest = i+1;
                if (dest >= steps.size()) continue;
                DialogueEdge option = insertEdge(chapter.getId(),steps.get(i),steps.get(dest),choice.path("label").asText(),c+1);
                origins.putArray("e"+option.getId()).add(i).add(c);
            }
        }
        ExtChapterBinding binding = bindingMapper.selectOne(new LambdaQueryWrapper<ExtChapterBinding>()
                .eq(ExtChapterBinding::getChapterId, chapter.getId()));
        binding.setScriptIndexJson(origins.toString());
        bindingMapper.updateById(binding);
        if (entryId != null) {
            chapter.setEntryNodeId(entryId);
            chapterMapper.updateById(chapter);
        }
    }

    private DialogueEdge insertEdge(Long chapterId, DialogueNode src, DialogueNode dst, String optionText, int sortOrder) {
        DialogueEdge edge = new DialogueEdge();
        edge.setChapterId(chapterId);
        edge.setSourceNodeId(src.getId());
        edge.setTargetNodeId(dst.getId());
        edge.setTargetNodeKey(dst.getNodeKey());
        edge.setOptionText(optionText);
        edge.setConditionExpr("");
        edge.setSortOrder(sortOrder);
        edgeMapper.insert(edge);
        if (optionText == null || optionText.isEmpty()) {
            src.setNextNodeKey(dst.getNodeKey());
            nodeMapper.updateById(src);
        }
        return edge;
    }

    // ---------- 无损写回内部实现 ----------

    private boolean emptyEnd(DialogueNode node) {
        return "END".equals(node.getNodeType()) && "single_end".equals(node.getRemark())
                && Objects.toString(node.getContent(), "").isEmpty();
    }

    private boolean populated(JsonNode array) {
        return array.isArray() && !array.isEmpty();
    }

    private void applyPetPoolWriteBack(ObjectNode rootObj, Map<String, String> mapping,
                                       String lookupKey, String currentKey, GraphVO graph) {
        String poolsKey = mapping.getOrDefault("poolsField", "pools");
        Assert.isTrue(rootObj.path(poolsKey).path(lookupKey).isArray(), "找不到原台词池，请检查文件与映射");
        ObjectNode poolsObj = (ObjectNode) rootObj.get(poolsKey);
        Assert.isTrue(lookupKey.equals(currentKey) || !poolsObj.has(currentKey), "台词池编号已存在");

        List<DialogueNode> ordered = traverseBfs(graph);
        ArrayNode arr = MAPPER.createArrayNode();
        for (DialogueNode n : ordered) {
            if (!emptyEnd(n)) arr.add(Objects.toString(n.getContent(), ""));
        }
        if (!lookupKey.equals(currentKey) && poolsObj.has(lookupKey)) {
            poolsObj.remove(lookupKey);
        }
        poolsObj.set(currentKey, arr);
    }

    private void applyEventArrayWriteBack(ObjectNode rootObj, Map<String, String> mapping,
                                          String lookupKey, String currentKey, GraphVO graph,
                                          Map<String, Object> customHeaders, boolean tower, ExtChapterBinding binding) throws IOException {
        String arrayKey = mapping.getOrDefault("rootArrayKey", "events");
        Assert.isTrue(rootObj.path(arrayKey).isArray(), "找不到原章节数组，请检查文件与映射");
        ArrayNode arr = (ArrayNode) rootObj.get(arrayKey);

        String idField = mapping.getOrDefault("idField", "id");
        String titleField = mapping.getOrDefault("titleField", "title");
        String summaryField = mapping.getOrDefault("summaryField", "summary");
        String linesField = mapping.getOrDefault("linesField", "lines");
        String chatField = mapping.getOrDefault("chatField", "chat_messages");
        String scriptField = mapping.getOrDefault("scriptField", "script");

        ObjectNode targetItem = null;
        int index = 0;
        for (JsonNode n : arr) {
            if (!n.isObject()) continue;
            String key = n.path(idField).asText("item_" + (++index));
            if (n.isObject() && lookupKey.equals(key)) {
                Assert.isNull(targetItem, "原文件存在重复章节编号");
                targetItem = (ObjectNode) n;
            } else if (currentKey.equals(key)) {
                throw new IllegalArgumentException("目标章节编号已存在");
            }
        }
        Assert.notNull(targetItem, "找不到原章节，请检查文件与映射");

        // 1. 写回自定义表头字段（不破坏原对象里未出现在 customHeaders 中的数值字段）
        for (Map.Entry<String, Object> h : customHeaders.entrySet()) {
            if (h.getKey().equals(linesField) || h.getKey().equals(chatField) || h.getKey().equals(scriptField)) {
                continue;
            }
            targetItem.set(h.getKey(), MAPPER.valueToTree(h.getValue()));
        }

        // 2. 写回核心标识、标题与梗概
        if (!lookupKey.equals(currentKey)) targetItem.put(idField, currentKey);
        if (targetItem.has(titleField) || !lookupKey.equals(graph.getChapter().getTitle())) {
            targetItem.put(titleField, graph.getChapter().getTitle());
        }
        if (StringUtils.hasText(summaryField) && (targetItem.has(summaryField) || StringUtils.hasText(graph.getChapter().getSummary()))) {
            targetItem.put(summaryField, graph.getChapter().getSummary() == null ? "" : graph.getChapter().getSummary());
        }

        // 与导入优先级一致。同一事件的聊天和旁白是独立文案，不进行相互转换。
        if (populated(targetItem.path(scriptField)) || (tower && TowerPlan.hasChoices(graph))) {
            writeBackTowerScript(targetItem, linesField, scriptField, graph, binding);
            return;
        }
        boolean chat = populated(targetItem.path(chatField));
        String body = chat ? chatField : linesField;
        JsonNode old = targetItem.path(body);
        ArrayNode output = MAPPER.createArrayNode();
        for (DialogueNode n : traverseBfs(graph)) {
            if (emptyEnd(n)) continue;
            String text = Objects.toString(n.getContent(), "");
            JsonNode previous = old.path(output.size());
            if (chat || previous.isObject()) {
                ObjectNode line = previous.isObject() ? previous.deepCopy() : MAPPER.createObjectNode();
                String who = chat ? "sender" : "speaker";
                if (chat || line.has(who)) line.put(who, toEnglishSpeakerId(n.getSpeaker()));
                line.put("text", text);
                output.add(line);
            } else {
                output.add(text);
            }
        }
        targetItem.set(body, output);
    }

    private void writeBackTowerScript(ObjectNode item, String linesField, String scriptField,
                                      GraphVO graph, ExtChapterBinding binding) throws IOException {
        JsonNode old = item.path(scriptField);
        JsonNode origins = StringUtils.hasText(binding.getScriptIndexJson())
                ? MAPPER.readTree(binding.getScriptIndexJson()) : MAPPER.createObjectNode();
        Set<Long> originalSteps = new HashSet<>();
        for (DialogueNode n : graph.getNodes()) {
            if (origins.has("n"+n.getId())) originalSteps.add(n.getId());
        }
        if (populated(old) && originalSteps.isEmpty())
            throw new TowerPlan.Draft("脚本缺少原步骤对应关系，请先备份草稿并重导");
        TowerPlan plan = new TowerPlan(graph,originalSteps);
        JsonNode lines = item.path(linesField);
        boolean mirror = !populated(old) || (lines.isArray() && lines.size()==old.size());
        for (int i=0;mirror && i<old.size();i++) mirror = lines.path(i).equals(old.path(i).path("text"));

        ObjectNode nextOrigins = MAPPER.createObjectNode();
        ArrayNode script = MAPPER.createArrayNode(), texts = MAPPER.createArrayNode();
        for (TowerPlan.Step planned : plan.steps) {
            DialogueNode node = planned.node();
            int i = script.size();
            String nodeKey = "n"+node.getId();
            JsonNode previous = old.path(origins.path(nodeKey).asInt(-1));
            ObjectNode step = previous.isObject() ? previous.deepCopy() : MAPPER.createObjectNode();
            nextOrigins.put(nodeKey,i);
            String speaker = toEnglishSpeakerId(node.getSpeaker());
            if (!previous.isObject() || previous.has("speaker") || !"hero".equals(speaker)) step.put("speaker",speaker);
            if (!Objects.equals(buildStepRemark(previous),Objects.toString(node.getRemark(),""))) {
                step.remove(List.of("portrait_pos","bg_id"));
                parseRemarkToStep(node.getRemark(),step);
            }
            String text = Objects.toString(node.getContent(),"");
            if (previous.has("text") || !text.isEmpty() || !previous.isObject()) step.put("text",text);
            texts.add(text);
            ArrayNode choices = MAPPER.createArrayNode();
            for (TowerPlan.Choice option : planned.choices()) {
                String edgeKey = "e"+option.edge().getId();
                JsonNode pos = origins.path(edgeKey);
                JsonNode prior = old.path(pos.path(0).asInt(-1)).path("choices").path(pos.path(1).asInt(-1));
                ObjectNode choice = prior.isObject() ? prior.deepCopy() : MAPPER.createObjectNode();
                nextOrigins.putArray(edgeKey).add(i).add(choices.size());
                choice.put("label",option.edge().getOptionText());
                DialogueNode reply = option.reply();
                if (reply != null) {
                    String value = Objects.toString(reply.getContent(),"");
                    if (!value.isEmpty() || prior.has("reply")) choice.put("reply",value);
                    String who = toEnglishSpeakerId(reply.getSpeaker());
                    if (prior.has("reply_speaker") || !who.equals(speaker) || !prior.isObject()) choice.put("reply_speaker",who);
                } else if (!prior.path("reply").asText("").isEmpty()) {
                    choice.remove(List.of("reply","reply_speaker"));
                }
                if (option.destination() != null) {
                    int dest = plan.positions.get(option.destination());
                    if (dest != i+1 || prior.path("next_step").asInt(-1)>=0) choice.put("next_step",dest);
                } else {
                    choice.remove("next_step");
                }
                choices.add(choice);
            }
            if (!choices.isEmpty()) step.set("choices",choices);
            else if (populated(previous.path("choices"))) step.remove("choices");
            script.add(step);
        }
        if (mirror) item.set(linesField,texts);
        item.set(scriptField,script);
        binding.setScriptIndexJson(nextOrigins.toString());
    }

    private List<DialogueNode> traverseBfs(GraphVO graph) {
        Map<Long, DialogueNode> byId = graph.getNodes().stream()
                .collect(Collectors.toMap(DialogueNode::getId, Function.identity()));
        Map<Long, List<DialogueEdge>> outMap = graph.getEdges().stream()
                .collect(Collectors.groupingBy(DialogueEdge::getSourceNodeId));
        List<DialogueNode> result = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Queue<DialogueNode> q = new ArrayDeque<>();

        for (DialogueNode n : graph.getNodes()) {
            if ("START".equalsIgnoreCase(n.getNodeType())) {
                visited.add(n.getId());
                q.offer(n);
            }
        }
        while (!q.isEmpty()) {
            DialogueNode cur = q.poll();
            result.add(cur);
            for (DialogueEdge e : outMap.getOrDefault(cur.getId(), Collections.emptyList())) {
                DialogueNode next = byId.get(e.getTargetNodeId());
                if (next != null && visited.add(next.getId())) {
                    q.offer(next);
                }
            }
        }
        return result;
    }

    // ---------- 辅助方法 ----------

    private String detectPreset(String fileName, JsonNode root) {
        String lower = fileName.toLowerCase();
        if (lower.contains("tower_events")) return "guaji_tower";
        if (lower.contains("day_events")) return "guaji_day";
        if (lower.contains("night_events")) return "guaji_night";
        if (lower.contains("endings")) return "guaji_endings";
        if (lower.contains("pet_lines") || root.has("pools")) return "guaji_pet_lines";
        if (root.has("endings")) return "guaji_endings";
        return "generic";
    }

    private String defaultCategoryName(String fileName) {
        return switch (fileName.toLowerCase()) {
            case "day_events.json" -> "白天随机事件";
            case "night_events.json" -> "夜晚篝火夜谈";
            case "tower_events.json" -> "试炼之塔 AVG";
            case "endings.json" -> "多结局文案";
            case "narrator_pet_lines.json" -> "说书人桌宠台词";
            default -> fileName.replaceFirst("(?i)\\.(json|csv)$", "");
        };
    }

    private Map<String, String> defaultFieldMapping(String preset, JsonNode root) {
        Map<String, String> m = new LinkedHashMap<>();
        switch (preset) {
            case "guaji_pet_lines" -> {
                m.put("poolsField", "pools");
            }
            case "guaji_endings" -> {
                m.put("rootArrayKey", "endings");
                m.put("idField", "id");
                m.put("titleField", "title");
                m.put("summaryField", "description");
                m.put("linesField", "epilogue_lines");
            }
            case "guaji_tower" -> {
                m.put("rootArrayKey", "events");
                m.put("idField", "id");
                m.put("titleField", "title");
                m.put("summaryField", "summary");
                m.put("linesField", "lines");
                m.put("scriptField", "script");
            }
            case "guaji_day" -> {
                m.put("rootArrayKey", "events");
                m.put("idField", "id");
                m.put("titleField", "title");
                m.put("summaryField", "summary");
                m.put("linesField", "lines");
                m.put("chatField", "chat_messages");
            }
            case "guaji_night" -> {
                m.put("rootArrayKey", "events");
                m.put("idField", "id");
                m.put("titleField", "title");
                m.put("summaryField", "summary");
                m.put("linesField", "lines");
            }
            default -> {
                String arrKey = "events";
                Iterator<Map.Entry<String, JsonNode>> it = root.fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    if (e.getValue().isArray()) {
                        arrKey = e.getKey();
                        break;
                    }
                }
                m.put("rootArrayKey", arrKey);
                m.put("idField", "id");
                m.put("titleField", "title");
                m.put("summaryField", "summary");
                m.put("linesField", "lines");
            }
        }
        return m;
    }

    private Map<String, Object> extractHeaders(ObjectNode obj, Set<String> bodyFields) {
        Map<String, Object> headers = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> it = obj.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            if (bodyFields.contains(e.getKey())) continue;
            if (e.getValue().isValueNode()) {
                headers.put(e.getKey(), MAPPER.convertValue(e.getValue(), Object.class));
            }
        }
        return headers;
    }

    private String buildStepRemark(JsonNode step) {
        List<String> parts = new ArrayList<>();
        if (step.has("portrait_pos") && StringUtils.hasText(step.get("portrait_pos").asText())) {
            parts.add("pos=" + step.get("portrait_pos").asText());
        }
        if (step.has("bg_id") && StringUtils.hasText(step.get("bg_id").asText())) {
            parts.add("bg=" + step.get("bg_id").asText());
        }
        return String.join(" ", parts);
    }

    private void parseRemarkToStep(String remark, ObjectNode step) {
        if (!StringUtils.hasText(remark)) return;
        for (String token : remark.trim().split("\\s+")) {
            if (token.startsWith("pos=") && token.length() > 4) {
                step.put("portrait_pos", token.substring(4));
            } else if (token.startsWith("bg=") && token.length() > 3) {
                step.put("bg_id", token.substring(3));
            }
        }
    }

    private String toChineseSpeaker(String raw) {
        String s = raw == null ? "" : raw.trim();
        return ID_TO_CN.getOrDefault(s, s.isEmpty() ? "旁白" : s);
    }

    private String toEnglishSpeakerId(String raw) {
        String s = raw == null ? "" : raw.trim();
        return CN_TO_ID.getOrDefault(s, s.isEmpty() ? "system" : s);
    }

    private Map<String, String> parseStringMap(String json) {
        if (!StringUtils.hasText(json)) return new LinkedHashMap<>();
        try {
            return MAPPER.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private Map<String, Object> parseObjectMap(String json) {
        if (!StringUtils.hasText(json)) return new LinkedHashMap<>();
        try {
            return MAPPER.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    // ---------- CSV 导入与无损写回实现 ----------

    private boolean isCsvFile(Path p) {
        return p.getFileName().toString().toLowerCase().endsWith(".csv");
    }

    private boolean isSupportedExtFile(Path p) {
        String lower = p.getFileName().toString().toLowerCase();
        return lower.endsWith(".json") || lower.endsWith(".csv");
    }

    private ImportFileResult importSingleCsvFile(Long projectId, Path file, String categoryName) throws IOException {
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        String content = raw.startsWith("\uFEFF") ? raw.substring(1) : raw;
        List<List<String>> rows = parseCsv(content);
        Assert.isTrue(!rows.isEmpty(), "CSV 文件为空: " + file.getFileName());

        List<String> headers = rows.get(0).stream().map(String::trim).toList();
        Assert.isTrue(!headers.isEmpty(), "CSV 缺少表头行: " + file.getFileName());

        String normalizedPath = file.toAbsolutePath().normalize().toString();
        ExtDataSource source = sourceMapper.selectOne(new LambdaQueryWrapper<ExtDataSource>()
                .eq(ExtDataSource::getProjectId, projectId)
                .eq(ExtDataSource::getFilePath, normalizedPath));

        Map<String, String> defaultMap = detectCsvMapping(headers);
        if (source == null) {
            source = new ExtDataSource();
            source.setProjectId(projectId);
            source.setCategoryName(categoryName);
            source.setFilePath(normalizedPath);
            source.setPresetType("csv_table");
            source.setFieldMappingJson(MAPPER.writeValueAsString(defaultMap));
            source.setAutoWriteback(1);
            source.setBackupCreated(0);
            source.setLastSyncAt(LocalDateTime.now());
            sourceMapper.insert(source);
        } else {
            source.setLastSyncAt(LocalDateTime.now());
            source.setUpdatedAt(LocalDateTime.now());
            sourceMapper.updateById(source);
        }

        Map<String, String> mapping = parseStringMap(source.getFieldMappingJson());
        if (mapping.isEmpty()) mapping = defaultMap;

        String idCol = mapping.getOrDefault("idField", headers.get(0));
        String titleCol = mapping.getOrDefault("titleField", "");
        String summaryCol = mapping.getOrDefault("summaryField", "");
        String speakerCol = mapping.getOrDefault("speakerField", "");
        String textCol = mapping.getOrDefault("textField", headers.size() > 1 ? headers.get(headers.size() - 1) : headers.get(0));
        String remarkCol = mapping.getOrDefault("remarkField", "");

        int idIdx = headers.indexOf(idCol);
        int titleIdx = headers.indexOf(titleCol);
        int summaryIdx = headers.indexOf(summaryCol);
        int speakerIdx = headers.indexOf(speakerCol);
        int textIdx = headers.indexOf(textCol);
        int remarkIdx = headers.indexOf(remarkCol);
        Assert.isTrue(idIdx >= 0, "CSV 表头未找到章节编号列 [" + idCol + "]");
        Assert.isTrue(idIdx != textIdx, "CSV 章节编号与台词正文必须使用不同列");
        Assert.isTrue(textIdx >= 0, "CSV 表头未找到台词正文列 [" + textCol + "]");

        // 按 id 列保序聚合成章节
        Map<String, List<List<String>>> grouped = new LinkedHashMap<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.stream().allMatch(s -> s == null || s.trim().isEmpty())) continue;
            String key = cellAt(row, idIdx).trim();
            if (key.isEmpty()) key = "row_" + r;
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }

        Set<String> coreCols = new HashSet<>(Arrays.asList(idCol, titleCol, summaryCol, speakerCol, textCol, remarkCol));
        int order = 1;
        for (Map.Entry<String, List<List<String>>> entry : grouped.entrySet()) {
            String itemKey = entry.getKey();
            List<List<String>> groupRows = entry.getValue();
            List<String> firstRow = groupRows.get(0);
            String title = titleIdx >= 0 && StringUtils.hasText(cellAt(firstRow, titleIdx)) ? cellAt(firstRow, titleIdx).trim() : itemKey;
            String summary = summaryIdx >= 0 ? cellAt(firstRow, summaryIdx).trim() : "";

            Map<String, Object> extraHeaders = new LinkedHashMap<>();
            for (int c = 0; c < headers.size(); c++) {
                String col = headers.get(c);
                if (!coreCols.contains(col)) {
                    extraHeaders.put(col, cellAt(firstRow, c));
                }
            }

            List<SimpleLine> lines = new ArrayList<>();
            for (List<String> row : groupRows) {
                String sp = speakerIdx >= 0 ? toChineseSpeaker(cellAt(row, speakerIdx)) : "旁白";
                String txt = cellAt(row, textIdx);
                String rmk = remarkIdx >= 0 ? cellAt(row, remarkIdx) : "";
                lines.add(new SimpleLine(sp, txt, rmk));
            }
            upsertLinearChapter(projectId, source.getId(), itemKey, title, summary, order++, lines, extraHeaders);
        }

        return new ImportFileResult(source, grouped.size());
    }

    private String applyCsvWriteBack(Path file, Map<String, String> mapping, String lookupKey, String currentKey,
                                     GraphVO graph, Map<String, Object> customHeaders) throws IOException {
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        boolean hasBom = raw.startsWith("\uFEFF");
        String content = hasBom ? raw.substring(1) : raw;
        List<List<String>> rows = parseCsv(content);
        Assert.isTrue(!rows.isEmpty(), "目标 CSV 文件为空");

        List<String> headers = new ArrayList<>(rows.get(0).stream().map(String::trim).toList());
        String idCol = mapping.getOrDefault("idField", headers.get(0));
        String titleCol = mapping.getOrDefault("titleField", "");
        String summaryCol = mapping.getOrDefault("summaryField", "");
        String speakerCol = mapping.getOrDefault("speakerField", "");
        String textCol = mapping.getOrDefault("textField", headers.size() > 1 ? headers.get(headers.size() - 1) : headers.get(0));
        String remarkCol = mapping.getOrDefault("remarkField", "");

        int idIdx = headers.indexOf(idCol);
        Assert.isTrue(idIdx >= 0, "CSV 表头未找到章节编号列 [" + idCol + "]");

        Assert.isTrue(headers.contains(textCol) && !idCol.equals(textCol), "请检查 CSV 编号与台词正文列映射");
        int originalColumns = headers.size();
        // 如用户在 customHeaders 中新增了扩展列，自动追加到表头末尾
        for (String extraKey : customHeaders.keySet()) {
            if (!headers.contains(extraKey)) {
                headers.add(extraKey);
            }
        }

        List<List<String>> outputRows = new ArrayList<>();
        outputRows.add(headers);

        List<List<String>> oldGroupRows = new ArrayList<>();
        int insertPos = -1;
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.stream().allMatch(s -> s == null || s.trim().isEmpty())) continue;
            if (lookupKey.equals(cellAt(row, idIdx).trim())) {
                if (insertPos < 0) insertPos = outputRows.size();
                oldGroupRows.add(row);
            } else {
                outputRows.add(padRow(row, headers.size()));
            }
        }

        List<DialogueNode> ordered = traverseBfs(graph);
        List<List<String>> newGroupRows = new ArrayList<>();
        List<String> templateRow = oldGroupRows.isEmpty() ? Collections.emptyList() : oldGroupRows.get(0);

        for (int i = 0; i < ordered.size(); i++) {
            DialogueNode n = ordered.get(i);
            if (("csv_single_end".equals(n.getRemark()) || "single_end".equals(n.getRemark())) && (n.getContent() == null || n.getContent().isEmpty())) {
                continue;
            }
            List<String> baseRow = i < oldGroupRows.size() ? oldGroupRows.get(i) : templateRow;
            List<String> built = new ArrayList<>(headers.size());
            for (int c = 0; c < headers.size(); c++) {
                String col = headers.get(c);
                if (col.equals(idCol)) {
                    built.add(currentKey);
                } else if (col.equals(titleCol)) {
                    built.add(graph.getChapter().getTitle() == null ? "" : graph.getChapter().getTitle());
                } else if (col.equals(summaryCol)) {
                    built.add(graph.getChapter().getSummary() == null ? "" : graph.getChapter().getSummary());
                } else if (col.equals(speakerCol)) {
                    built.add(n.getSpeaker() == null ? "" : n.getSpeaker());
                } else if (col.equals(textCol)) {
                    built.add(n.getContent() == null ? "" : n.getContent());
                } else if (col.equals(remarkCol)) {
                    built.add(n.getRemark() == null ? "" : n.getRemark());
                } else if (customHeaders.containsKey(col)) {
                    Object v = customHeaders.get(col);
                    String value = v == null ? "" : String.valueOf(v);
                    // 未编辑的附加列沿用逐行值，不把首行奖励等数据复制到其他台词。
                    built.add(c < originalColumns && value.equals(cellAt(templateRow,c))
                            ? cellAt(baseRow,c) : value);
                } else {
                    built.add(cellAt(baseRow, c));
                }
            }
            newGroupRows.add(built);
        }

        if (insertPos < 0) {
            outputRows.addAll(newGroupRows);
        } else {
            outputRows.addAll(insertPos, newGroupRows);
        }

        StringBuilder sb = new StringBuilder();
        if (hasBom) sb.append('\uFEFF');
        for (List<String> row : outputRows) {
            for (int c = 0; c < row.size(); c++) {
                if (c > 0) sb.append(',');
                sb.append(escapeCsvCell(row.get(c)));
            }
            sb.append("\r\n");
        }
        return sb.toString();
    }

    private Map<String, String> detectCsvMapping(List<String> headers) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("idField", matchHeader(headers, List.of("chapter_id", "event_id", "id", "章节编号", "事件编号", "编号"), headers.get(0)));
        String title = matchHeader(headers, List.of("title", "chapter_title", "标题", "章节标题"), "");
        if (!title.isEmpty()) map.put("titleField", title);
        String summary = matchHeader(headers, List.of("summary", "description", "梗概", "简介"), "");
        if (!summary.isEmpty()) map.put("summaryField", summary);
        String speaker = matchHeader(headers, List.of("speaker", "sender", "说话人", "角色"), "");
        if (!speaker.isEmpty()) map.put("speakerField", speaker);
        String text = matchHeader(headers, List.of("text", "content", "line", "dialogue", "台词", "正文", "内容"),
                headers.size() > 1 ? headers.get(headers.size() - 1) : headers.get(0));
        map.put("textField", text);
        String remark = matchHeader(headers, List.of("remark", "note", "备注"), "");
        if (!remark.isEmpty()) map.put("remarkField", remark);
        return map;
    }

    private String matchHeader(List<String> headers, List<String> candidates, String fallback) {
        for (String cand : candidates) {
            for (String h : headers) {
                if (h.equalsIgnoreCase(cand)) return h;
            }
        }
        return fallback;
    }

    private List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && text.charAt(i + 1) == '"') {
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
                    row.add(cell.toString());
                    cell.setLength(0);
                } else if (ch == '\r') {
                    if (i + 1 < len && text.charAt(i + 1) == '\n') i++;
                    row.add(cell.toString());
                    cell.setLength(0);
                    rows.add(row);
                    row = new ArrayList<>();
                } else if (ch == '\n') {
                    row.add(cell.toString());
                    cell.setLength(0);
                    rows.add(row);
                    row = new ArrayList<>();
                } else {
                    cell.append(ch);
                }
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }

    private String escapeCsvCell(String val) {
        if (val == null) return "";
        if (val.contains(",") || val.contains("\"") || val.contains("\n") || val.contains("\r")) {
            return "\"" + val.replace("\"", "\"\"") + "\"";
        }
        return val;
    }

    private String cellAt(List<String> row, int idx) {
        if (row == null || idx < 0 || idx >= row.size() || row.get(idx) == null) return "";
        return row.get(idx);
    }

    private List<String> padRow(List<String> row, int targetSize) {
        List<String> out = new ArrayList<>(targetSize);
        for (int i = 0; i < targetSize; i++) {
            out.add(cellAt(row, i));
        }
        return out;
    }
}
