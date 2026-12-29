package com.dialogue;

import com.dialogue.config.ExternalSchemaInitializer;
import com.dialogue.entity.*;
import com.dialogue.mapper.*;
import com.dialogue.service.ExternalSyncService;
import com.dialogue.service.GameItemService;
import com.dialogue.service.TextAuditService;
import com.dialogue.vo.TextAuditVO;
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
        "spring.datasource.url=jdbc:h2:mem:dialogue_items;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=LEVEL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class GameItemServiceTest {

    @Autowired
    private JdbcTemplate db;
    @Autowired
    private ExternalSchemaInitializer schemaInitializer;
    @Autowired
    private GameItemService itemService;
    @Autowired
    private ExternalSyncService syncService;
    @Autowired
    private TextAuditService auditService;
    @Autowired
    private ProjectMapper projectMapper;
    @Autowired
    private DialogueChapterMapper chapterMapper;
    @Autowired
    private DialogueNodeMapper nodeMapper;
    @Autowired
    private DialogueEdgeMapper edgeMapper;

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
        db.execute("DELETE FROM game_item");
    }

    @Test
    void importFullGameDirectoryLosslessWritebackAndDialogueLink(@TempDir Path tempDir) throws Exception {
        Path dataDir = tempDir.resolve("data");
        Path iconDir = tempDir.resolve("assets/icons/items");
        Path colIconDir = tempDir.resolve("assets/icons/collectibles");
        Files.createDirectories(dataDir);
        Files.createDirectories(iconDir);
        Files.createDirectories(colIconDir);
        // 写入最小合法 1x1 PNG 头供文件存在检测
        Files.write(iconDir.resolve("traveler_sword.png"), new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47});
        Files.write(colIconDir.resolve("col_starlight_pebble.png"), new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47});

        Files.writeString(dataDir.resolve("equipment_sets.json"), """
                {
                  "sets": {
                    "m17_wind": { "name": "轻风套装", "max_pieces": 3 }
                  }
                }
                """, StandardCharsets.UTF_8);

        String rawItemsJson = """
                {
                  "slot_names": { "weapon": "武器" },
                  "items": [
                    {
                      "id": "traveler_sword",
                      "name": "旅人短剑",
                      "category": "equipment",
                      "slot": "weapon",
                      "set_id": "m17_wind",
                      "stats": { "str": 2, "int": 0, "spd": 1, "luk": 0 },
                      "sell_gold": 10,
                      "craft_requires_count": 2,
                      "craft_cost_gold": 30,
                      "craft_result_id": "steel_sword",
                      "idle_drop_chance": 0.008,
                      "flavor_text": "剑柄上的皮绳已经磨旧，握起来却很顺手。"
                    },
                    {
                      "id": "old_watch",
                      "name": "旧怀表",
                      "category": "key_item",
                      "consume_on_use": false,
                      "flavor_text": "打开表盖，听见微弱而规律的滴答声。"
                    }
                  ]
                }
                """;
        Path itemsFile = dataDir.resolve("items.json");
        Files.writeString(itemsFile, rawItemsJson, StandardCharsets.UTF_8);

        Path shopFile = dataDir.resolve("travel_shop.json");
        Files.writeString(shopFile, """
                {
                  "version": 1,
                  "products": [
                    {
                      "item_id": "traveler_sword",
                      "price_gold": 55,
                      "stock_per_day": 3,
                      "flavor_text": "一柄轻巧的短剑，握在手里刚刚好。"
                    }
                  ]
                }
                """, StandardCharsets.UTF_8);

        Path collectiblesFile = dataDir.resolve("collectibles.json");
        Files.writeString(collectiblesFile, """
                {
                  "collectibles": [
                    {
                      "id": "col_starlight_pebble",
                      "name": "星光露珠石",
                      "category": "小物",
                      "description": "半透明小石子。",
                      "flavor_text": "「等夜里再拿出来给火堆看。」"
                    }
                  ]
                }
                """, StandardCharsets.UTF_8);

        Path minigameFile = dataDir.resolve("minigame_sokoban.json");
        Files.writeString(minigameFile, """
                [
                  {
                    "id": "sk_01",
                    "name": "初次搬运",
                    "grid": ["###", "#@#", "###"],
                    "first_clear_gold": 3,
                    "first_clear_collectible": "sokoban_stamp_01"
                  }
                ]
                """, StandardCharsets.UTF_8);

        Project p = new Project();
        p.setName("测试道具库项目");
        p.setCode("TEST_ITEMS");
        p.setGenre("RPG");
        projectMapper.insert(p);

        Map<String, Object> imp = itemService.importFromPath(p.getId(), dataDir.toString());
        assertEquals(4, imp.get("totalParsed"));
        assertEquals(4, imp.get("created"));

        @SuppressWarnings("unchecked")
        List<GameItem> list = (List<GameItem>) itemService.listProjectItems(p.getId()).get("items");
        assertEquals(4, list.size());

        GameItem sword = list.stream().filter(i -> "traveler_sword".equals(i.getItemCode())).findFirst().orElseThrow();
        assertEquals("旅人短剑", sword.getName());
        assertEquals("equipment", sword.getCategory());
        assertEquals("武器", sword.getSubCategory());
        assertTrue(Boolean.TRUE.equals(sword.getHasFileIcon()));
        assertTrue(sword.getStatsSummary().contains("轻风套装(3件套)"));
        assertTrue(sword.getStatsSummary().contains("补给铺: 55G"));
        assertEquals("一柄轻巧的短剑，握在手里刚刚好。", sword.getShopFlavorText());

        // 修改定名、风味寄语、补给铺寄语与曾用名别称，验证原位无损写回且保留所有数值字段
        sword.setName("旧皮绳短剑");
        sword.setAliases("旅人短剑,新手短剑");
        sword.setFlavorText("皮绳虽旧，剑刃依然清亮。");
        sword.setShopFlavorText("摆在木架最顺手的位置。");
        sword.setNoteTags("<起始装备>\n<第一章触发>");
        GameItem updated = itemService.updateItem(sword.getId(), sword);
        assertEquals("SYNCED", updated.getLastSyncStatus());

        String afterItemsText = Files.readString(itemsFile, StandardCharsets.UTF_8);
        assertTrue(afterItemsText.contains("\"name\": \"旧皮绳短剑\""));
        assertTrue(afterItemsText.contains("\"flavor_text\": \"皮绳虽旧，剑刃依然清亮。\""));
        assertTrue(afterItemsText.contains("\"idle_drop_chance\": 0.008"), "原数值字段必须完整保留");
        assertFalse(afterItemsText.contains("noteTags"), "策划备注不得污染运行 JSON");
        assertTrue(Files.exists(dataDir.resolve("items.json.bak")), "首次写回必须生成 .bak 备份");

        String afterShopText = Files.readString(shopFile, StandardCharsets.UTF_8);
        assertTrue(afterShopText.contains("摆在木架最顺手的位置。"));
        assertTrue(afterShopText.contains("\"stock_per_day\": 3"));

        // 建立测试章节验证：反向引用追踪 + 术语别称检测 + 一键批量替换台词旧道具名
        DialogueChapter ch = new DialogueChapter();
        ch.setProjectId(p.getId());
        ch.setChapterCode("CH_ITEM");
        ch.setTitle("道具联动章节");
        chapterMapper.insert(ch);

        DialogueNode n1 = new DialogueNode();
        n1.setChapterId(ch.getId());
        n1.setNodeKey("N001");
        n1.setNodeType("START");
        n1.setSpeaker("勇者");
        n1.setContent("我握紧了手里的旅人短剑，又摸了摸口袋里的旧怀表。");
        nodeMapper.insert(n1);

        DialogueEdge e1 = new DialogueEdge();
        e1.setChapterId(ch.getId());
        e1.setSourceNodeId(n1.getId());
        e1.setTargetNodeId(n1.getId());
        e1.setTargetNodeKey("N001");
        e1.setOptionText("擦拭旅人短剑");
        e1.setConditionExpr("has_item('traveler_sword')");
        edgeMapper.insert(e1);

        // 1) 台词一致性检查应抓出旧名“旅人短剑”
        TextAuditVO audit = auditService.auditChapter(ch.getId(), 80);
        assertFalse(audit.getGlossaryWarnings().isEmpty());
        assertEquals("旅人短剑", audit.getGlossaryWarnings().get(0).getUsedAlias());

        // 2) 反向引用追踪应同时命中节点与分支
        List<GameItemService.ItemReference> refs = itemService.findReferences(p.getId(), sword.getId());
        assertEquals(2, refs.size());

        // 3) 一键批量替换旧道具名
        Map<String, Object> rep = itemService.replaceNameInDialogue(p.getId(), "旅人短剑", "旧皮绳短剑", syncService);
        assertEquals(1, rep.get("updatedNodes"));
        assertEquals(1, rep.get("updatedEdges"));
        assertTrue(nodeMapper.selectById(n1.getId()).getContent().contains("旧皮绳短剑"));
        assertEquals("擦拭旧皮绳短剑", edgeMapper.selectById(e1.getId()).getOptionText());
    }
}
