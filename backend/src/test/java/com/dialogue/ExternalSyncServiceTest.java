package com.dialogue;

import com.dialogue.config.ExternalSchemaInitializer;
import com.dialogue.entity.DialogueChapter;
import com.dialogue.entity.DialogueNode;
import com.dialogue.entity.ExtChapterBinding;
import com.dialogue.entity.ExtDataSource;
import com.dialogue.entity.Project;
import com.dialogue.mapper.DialogueChapterMapper;
import com.dialogue.mapper.DialogueNodeMapper;
import com.dialogue.mapper.ProjectMapper;
import com.dialogue.service.ExternalSyncService;
import com.dialogue.service.GraphWriteService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:dialogue;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=LEVEL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class ExternalSyncServiceTest {

    @Autowired
    private JdbcTemplate db;
    @Autowired
    private ExternalSchemaInitializer schemaInitializer;
    @Autowired
    private ExternalSyncService syncService;
    @Autowired
    private ProjectMapper projectMapper;
    @Autowired
    private DialogueChapterMapper chapterMapper;
    @Autowired
    private DialogueNodeMapper nodeMapper;
    @Autowired
    private GraphWriteService graphWriteService;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @BeforeEach
    void resetDb() throws Exception {
        String sql = Files.readString(Path.of("sql/init.sql"));
        sql = sql.substring(sql.indexOf("DROP TABLE"))
                .replaceAll("(?m)^--.*$", "")
                .replaceAll("(?m) ENGINE=InnoDB[^;]+;", ";");
        for (String statement : sql.split(";")) {
            if (!statement.isBlank()) db.execute(statement);
        }
        schemaInitializer.initTables();
        db.execute("DELETE FROM ext_chapter_binding");
        db.execute("DELETE FROM ext_data_source");
    }

    @Test
    void importEditAndLosslessWriteBack(@TempDir Path tempDir) throws Exception {
        // 1. 准备包含额外数值字段的模拟 guaji tower_events.json
        Path towerFile = tempDir.resolve("tower_events.json");
        String sampleJson = """
                {
                  "events": [
                    {
                      "id": "tower_001_pre",
                      "title": "旧书廊 · 启程",
                      "type": "tower_story",
                      "event_kind": "special",
                      "speaker": "hero",
                      "summary": "原始梗概",
                      "reward_gold": 999,
                      "lines": ["第一句", "第二句", "第三句"],
                      "script": [
                        { "speaker": "hero", "portrait_pos": "left", "bg_id": "tower_library", "camera": {"zoom": 2}, "text": "第一句" },
                        {
                          "speaker": "hero",
                          "portrait_pos": "left",
                          "text": "第二句",
                          "choices": [
                            { "label": "选项A", "reply": "回复A", "reply_speaker": "priest", "cost": 7 },
                            { "label": "选项B", "reply": "回复B", "reply_speaker": "mage" }
                          ]
                        },
                        { "speaker": "hero", "portrait_pos": "center", "text": "第三句" }
                      ],
                      "floor": 1,
                      "timing": "pre"
                    }
                  ]
                }
                """;
        Files.writeString(towerFile, sampleJson, StandardCharsets.UTF_8);

        Project project = new Project();
        project.setName("外部联调测试项目");
        project.setCode("EXT_SYNC_TEST");
        project.setGenre("AVG");
        project.setStatus(1);
        projectMapper.insert(project);

        // 2. 目录导入 + 自动识别分类
        Map<String, Object> imported = syncService.importFromPath(project.getId(), tempDir.toString(), "", "auto");
        assertEquals(1, imported.get("importedFileCount"));
        assertEquals(1, imported.get("importedChapterCount"));

        Map<String, Object> list = syncService.listProjectBindings(project.getId());
        @SuppressWarnings("unchecked")
        List<ExtDataSource> sources = (List<ExtDataSource>) list.get("sources");
        @SuppressWarnings("unchecked")
        List<ExtChapterBinding> bindings = (List<ExtChapterBinding>) list.get("bindings");
        assertEquals(1, sources.size());
        assertEquals(1, bindings.size());
        assertEquals("试炼之塔 AVG", sources.get(0).getCategoryName());

        // 3. 自定义分类名称
        ExtDataSource renamed = syncService.updateSource(sources.get(0).getId(), Map.of("categoryName", "主线试炼塔剧情"));
        assertEquals("主线试炼塔剧情", renamed.getCategoryName());

        // 4. 修改第一句台词 + 修改引用代码和表头，并触发自动写回
        Long chapterId = bindings.get(0).getChapterId();
        List<DialogueNode> nodes = nodeMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DialogueNode>()
                        .eq(DialogueNode::getChapterId, chapterId));
        DialogueNode startNode = nodes.stream().filter(n -> "START".equals(n.getNodeType())).findFirst().orElseThrow();
        startNode.setContent("改写后的第一句台词");
        graphWriteService.updateNode(startNode.getId(), startNode);

        Map<String, Object> metaRes = syncService.updateChapterMeta(chapterId, Map.of(
                "itemKey", "tower_001_pre_v2",
                "title", "旧书廊 · 正式版",
                "summary", "新梗概",
                "customHeadersJson", "{\"type\":\"tower_story\",\"floor\":1,\"timing\":\"pre\",\"custom_tag\":\"act1\"}"
        ));
        @SuppressWarnings("unchecked")
        Map<String, Object> wb = (Map<String, Object>) metaRes.get("writeback");
        assertNotNull(wb);
        assertEquals("SYNCED", wb.get("status"));

        // 5. 验证 .bak 自动生成且原 JSON 中未触碰的 reward_gold=999 无损保留
        assertTrue(Files.exists(Path.of(towerFile.toString() + ".bak")));
        JsonNode updatedRoot = MAPPER.readTree(Files.readString(towerFile, StandardCharsets.UTF_8));
        JsonNode ev = updatedRoot.get("events").get(0);
        assertEquals("tower_001_pre_v2", ev.get("id").asText());
        assertEquals("旧书廊 · 正式版", ev.get("title").asText());
        assertEquals("新梗概", ev.get("summary").asText());
        assertEquals(999, ev.get("reward_gold").asInt(), "未触碰的数值字段必须无损保留");
        assertEquals("act1", ev.get("custom_tag").asText());
        assertEquals(2, ev.at("/script/0/camera/zoom").asInt());
        assertEquals(7, ev.at("/script/1/choices/0/cost").asInt());
        assertEquals("改写后的第一句台词", ev.at("/lines/0").asText());
        assertEquals("改写后的第一句台词", ev.get("script").get(0).get("text").asText());
        assertEquals(2, ev.get("script").get(1).get("choices").size());
        assertEquals("选项A", ev.get("script").get(1).get("choices").get(0).get("label").asText());
        assertEquals("priest", ev.get("script").get(1).get("choices").get(0).get("reply_speaker").asText());

        // 6. 构造一个缺出口的草稿节点，验证写前校验会拦截写回、不污染原文件
        DialogueNode orphan = new DialogueNode();
        orphan.setChapterId(chapterId);
        orphan.setNodeKey("N_BROKEN");
        orphan.setNodeType("DIALOGUE");
        orphan.setSpeaker("勇者");
        orphan.setContent("未连线的草稿");
        graphWriteService.createNode(orphan);

        Map<String, Object> draftWb = syncService.writeBackChapter(chapterId, false);
        assertEquals("DRAFT", draftWb.get("status"));
        assertTrue(Files.readString(towerFile, StandardCharsets.UTF_8).contains("改写后的第一句台词"));
        assertFalse(Files.readString(towerFile, StandardCharsets.UTF_8).contains("未连线的草稿"));

        // 清理测试章节
        syncService.deleteSource(sources.get(0).getId(), true);
        DialogueChapter gone = chapterMapper.selectById(chapterId);
        assertNull(gone);
    }

    @Test
    void importCsvEditAndLosslessWriteBack(@TempDir Path tempDir) throws Exception {
        Path csvFile = tempDir.resolve("campfire_lines.csv");
        String sampleCsv = "\uFEFFchapter_id,title,speaker,text,reward_gold,remark\r\n"
                + "night_01,篝火夜谈,勇者,\"今晚风很轻,很舒服\",50,开场\r\n"
                + "night_01,篝火夜谈,牧师,先喝点热茶吧,75,收尾\r\n"
                + "night_02,星空下,魔法师,星星亮了,80,单句\r\n";
        Files.writeString(csvFile, sampleCsv, StandardCharsets.UTF_8);

        Project project = new Project();
        project.setName("CSV测试项目");
        project.setCode("CSV_SYNC_TEST");
        project.setGenre("AVG");
        project.setStatus(1);
        projectMapper.insert(project);

        Map<String, Object> imported = syncService.importFromPath(project.getId(), csvFile.toString(), "篝火文案表", "auto");
        assertEquals(1, imported.get("importedFileCount"));
        assertEquals(2, imported.get("importedChapterCount"));

        Map<String, Object> list = syncService.listProjectBindings(project.getId());
        @SuppressWarnings("unchecked")
        List<ExtDataSource> sources = (List<ExtDataSource>) list.get("sources");
        @SuppressWarnings("unchecked")
        List<ExtChapterBinding> bindings = (List<ExtChapterBinding>) list.get("bindings");
        assertEquals("csv_table", sources.get(0).getPresetType());
        assertEquals("篝火文案表", sources.get(0).getCategoryName());

        ExtChapterBinding b1 = bindings.stream().filter(b -> "night_01".equals(b.getItemKey())).findFirst().orElseThrow();
        List<DialogueNode> nodes = nodeMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DialogueNode>()
                        .eq(DialogueNode::getChapterId, b1.getChapterId()));
        DialogueNode start = nodes.stream().filter(n -> "START".equals(n.getNodeType())).findFirst().orElseThrow();
        start.setContent("改写后，带逗号与\"引号\"的台词");
        graphWriteService.updateNode(start.getId(), start);

        Map<String, Object> wb = syncService.writeBackChapter(b1.getChapterId(), false);
        assertEquals("SYNCED", wb.get("status"));
        assertTrue(Files.exists(Path.of(csvFile.toString() + ".bak")));

        String after = Files.readString(csvFile, StandardCharsets.UTF_8);
        assertTrue(after.startsWith("\uFEFF"), "应保留 UTF-8 BOM 以兼容 Excel");
        assertTrue(after.contains("\"改写后，带逗号与\"\"引号\"\"的台词\""));
        assertTrue(after.contains("先喝点热茶吧,75,收尾"), "同一章节的附加列应保留每行各自的值");
        assertTrue(after.contains(",50,"), "未触碰的 reward_gold 列必须保留");
        assertTrue(after.contains("night_02,星空下,魔法师,星星亮了,80,单句"), "其他章节行不得被破坏");
    }

    @Autowired
    private com.dialogue.controller.ProjectController projects;

    private Project newProject(String code) {
        Project p = new Project();
        p.setCode(code);
        p.setName(code);
        p.setGenre("AVG");
        p.setStatus(1);
        projectMapper.insert(p);
        return p;
    }

    @Test
    void deleteBindingsWithChapterAndProject(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("sample.csv");
        String original = "id,text\na,one\nb,two\n";
        Files.writeString(file, original);
        Project p = newProject("CLEAN"), other = newProject("KEEP");
        for (Project project : List.of(p, other))
            syncService.importFromPath(project.getId(), file.toString(), "", "auto");
        Long chapterId = chapterMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DialogueChapter>()
                .eq(DialogueChapter::getProjectId,p.getId())).get(0).getId();
        graphWriteService.deleteChapter(chapterId);
        int remaining = ((List<?>)syncService.listProjectBindings(p.getId()).get("bindings")).size();
        projects.delete(p.getId(), true);
        assertAll(
            () -> assertEquals(1, remaining),
            () -> assertEquals(1, db.queryForObject("select count(*) from ext_data_source", Integer.class)),
            () -> assertEquals(2, db.queryForObject("select count(*) from ext_chapter_binding", Integer.class)),
            () -> assertEquals(2, ((List<?>)syncService.listProjectBindings(other.getId()).get("bindings")).size()),
            () -> assertEquals(original, Files.readString(file))
        );
    }

    @Test
    void rootArrayRoundTripAndImportStatus(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("story.json");
        Files.writeString(file, "[{\"id\":\"abc\",\"lines\":[\"hello\"],\"reward\":12}]");
        Project p = newProject("ARRAY");
        syncService.importFromPath(p.getId(), file.toString(), "", "auto");
        ExtChapterBinding binding = (ExtChapterBinding)((List<?>)syncService.listProjectBindings(p.getId()).get("bindings")).get(0);
        assertEquals("IMPORTED", binding.getLastWritebackStatus());
        assertFalse(Files.exists(Path.of(file + ".bak")));
        assertEquals("SYNCED", syncService.writeBackChapter(binding.getChapterId(), false).get("status"));
        JsonNode root = MAPPER.readTree(Files.readString(file));
        assertTrue(root.isArray());
        assertEquals(12, root.get(0).get("reward").asInt());
        assertEquals(1, root.size());
    }

    @Test
    void directorySelectionAndDuplicateImport(@TempDir Path dir) throws Exception {
        Project p = newProject("MIXED");
        Files.writeString(dir.resolve("narrator_pet_lines.json"), "{\"pools\":{\"idle\":[\"hello\"]}}");
        Files.writeString(dir.resolve("extra.csv"), "id,text\na,sample\n");
        var first = syncService.importFromPath(p.getId(),dir.toString(),"","auto");
        assertEquals(List.of("extra.csv"),first.get("ignoredFiles"));
        var all = syncService.importFromPath(p.getId(),dir.toString(),"","auto",true);
        assertEquals(1,all.get("importedFileCount"));
        assertEquals(List.of("narrator_pet_lines.json"),all.get("skippedFiles"));
        var again = syncService.importFromPath(p.getId(),dir.toString(),"","auto",true);
        assertEquals(0,again.get("importedFileCount"));
        assertEquals(2,((List<?>)syncService.listProjectBindings(p.getId()).get("bindings")).size());
    }

    @Test
    void separateChatAndNarrationPreserveSourceFormatting(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("day_events.json");
        String raw = "\uFEFF{\r\n\t\"events\": [{\"id\":\"demo\", \"title\":\"日间\", "
                + "\"lines\":[\"独立旁白\"], \"chat_messages\":[\r\n"
                + "\t\t{\"sender\":\"narrator\", \"text\":\"原话\", \"delay\":0.50},\r\n"
                + "\t\t{\"sender\":\"hero\", \"text\":\"  空格  \"}\r\n\t]}]\r\n}";
        Files.writeString(file, raw);
        Project project = newProject("DAY_FMT");
        syncService.importFromPath(project.getId(),file.toString(),"","auto");
        var b = (ExtChapterBinding)((List<?>)syncService.listProjectBindings(project.getId()).get("bindings")).get(0);
        Long id = b.getChapterId();
        assertEquals("SYNCED",syncService.writeBackChapter(id,false).get("status"));
        assertEquals(raw, Files.readString(file));
        DialogueNode first = nodeMapper.selectById(chapterMapper.selectById(id).getEntryNodeId());
        String replacement = "  “晨光”🌙\n\"第二行\"  ";
        first.setContent(replacement);
        graphWriteService.updateNode(first.getId(),first);
        assertEquals("SYNCED",syncService.writeBackChapter(id,false).get("status"));
        assertEquals(raw.replace("\"原话\"",MAPPER.writeValueAsString(replacement)), Files.readString(file));
        assertEquals(raw,Files.readString(Path.of(file+".bak")));
    }

    @Test
    void plainTowerNeverAcquiresSyntheticScript(@TempDir Path dir) throws Exception {
        Project project = newProject("PLAIN_TOWER");
        Path file = dir.resolve("tower_events.json");
        String raw = "{\"events\":[{\"id\":\"T\",\"lines\":[\"A\", \"\", \" B \"]}]}";
        Files.writeString(file,raw);
        syncService.importFromPath(project.getId(),file.toString(),"","auto");
        var binding = (ExtChapterBinding)((List<?>)syncService.listProjectBindings(project.getId()).get("bindings")).get(0);
        assertEquals("SYNCED",syncService.writeBackChapter(binding.getChapterId(),false).get("status"));
        assertEquals(raw,Files.readString(file));
        Files.writeString(file,"{\"events\":[]}");
        assertEquals("ERROR",syncService.writeBackChapter(binding.getChapterId(),false).get("status"));
        assertEquals("{\"events\":[]}",Files.readString(file));
    }

    @Test
    void poolKeepsBlankEntriesAndOriginalLineBreaks(@TempDir Path dir) throws Exception {
        Project project = newProject("POOL_FMT");
        Path file = dir.resolve("narrator_pet_lines.json");
        String raw = "{\"version\":2,\"pools\":{\"idle\":[\"  A \",\"\", \"  \"]}}\n";
        Files.writeString(file,raw);
        syncService.importFromPath(project.getId(),file.toString(),"","auto");
        var binding = (ExtChapterBinding)((List<?>)syncService.listProjectBindings(project.getId()).get("bindings")).get(0);
        assertEquals("SYNCED",syncService.writeBackChapter(binding.getChapterId(),false).get("status"));
        assertEquals(raw,Files.readString(file));
    }
}
