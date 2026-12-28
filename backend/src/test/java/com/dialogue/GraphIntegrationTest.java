package com.dialogue;

import com.dialogue.entity.*;
import com.dialogue.service.*;
import com.dialogue.service.GraphWriteService.Position;
import com.dialogue.vo.GraphVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:dialogue;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=LEVEL",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password="})
@AutoConfigureMockMvc
class GraphIntegrationTest {
    @Autowired JdbcTemplate db;
    @Autowired MockMvc http;
    @Autowired ChapterGraphService graphs;
    @Autowired GraphWriteService writes;
    @Autowired ChapterVersionService versions;
    @Autowired IntegrityCheckService checks;
    @Autowired DialogueExportService exports;

    @BeforeEach
    void resetInMemoryData() throws Exception {
        try (var c = db.getDataSource().getConnection()) {
            assertTrue(c.getMetaData().getURL().startsWith("jdbc:h2:mem:dialogue"));
        }
        String sql = Files.readString(Path.of("sql/init.sql"));
        sql = sql.substring(sql.indexOf("DROP TABLE"))
                .replaceAll("(?m)^--.*$", "")
                .replaceAll("(?m) ENGINE=InnoDB[^;]+;", ";");
        for (String statement : sql.split(";")) {
            if (!statement.isBlank()) db.execute(statement);
        }
    }

    @Test
    void branchAndMerge() throws Exception {
        http.perform(get("/api/chapters/1/integrity-check"))
                .andExpect(jsonPath("$.data.totalNodes").value(8))
                .andExpect(jsonPath("$.data.totalEdges").value(9))
                .andExpect(jsonPath("$.data.passed").value(true))
                .andExpect(jsonPath("$.data.warningCount").value(0));
    }

    @Test
    void brokenPathAndCycle() {
        var r = checks.checkChapter(2L);
        assertEquals(4, r.getErrorCount());
        assertEquals(1, r.getWarningCount());
        assertEquals("C2_005", r.getOrphanNodes().get(0).getNodeKey());
        assertEquals(List.of("C2_002","C2_003","C2_002"), r.getCycles().get(0).getPathKeys());
    }

    @Test
    void rejectCrossChapterAndRetainOriginalEdge() throws Exception {
        http.perform(put("/api/edges/1").contentType("application/json").content("{\"targetNodeId\":10}"))
                .andExpect(jsonPath("$.code").value(400));
        assertEquals(2L, graphs.load(1L).getEdges().get(0).getTargetNodeId());
    }

    @Test
    void mixedLayoutRollsBackEarlierUpdates() {
        assertThrows(IllegalArgumentException.class, () -> writes.layout(1L,
                List.of(new Position(1L, 999.0, 200.0), new Position(10L, 10.0, 10.0))));
        assertEquals(80.0, graphs.load(1L).getNodes().get(0).getPosX());
    }

    @Test
    void layoutPersists() throws Exception {
        http.perform(put("/api/chapters/1/positions").contentType("application/json")
                .content("[{\"id\":1,\"posX\":42,\"posY\":75}]")).andExpect(jsonPath("$.code").value(200));
        assertEquals(42.0, graphs.load(1L).getNodes().get(0).getPosX());
    }

    @Test
    void renameAndDeleteMerge() {
        var patch = new DialogueNode();
        patch.setNodeKey("MERGE");
        writes.updateNode(7L, patch);
        var g = graphs.load(1L);
        assertEquals(3, g.getEdges().stream().filter(e -> "MERGE".equals(e.getTargetNodeKey())).count());
        assertEquals(3, g.getNodes().stream().filter(n -> "MERGE".equals(n.getNextNodeKey())).count());
        assertTrue(checks.checkChapter(1L).isPassed());
        writes.deleteNode(7L);
        assertEquals(5, graphs.load(1L).getEdges().size());
        var r = checks.checkChapter(1L);
        assertEquals(3, r.getDeadEndNodes().size());
        assertEquals(0, r.getBrokenTargets().size());
        assertEquals(1, r.getWarningCount());
    }

    @Test
    void restoreRemapsEntryAndEdges() throws Exception {
        var v = versions.createSnapshot(1L, "v3", "测试", "test");
        writes.deleteNode(1L);
        assertNotNull(checks.checkChapter(1L).getEntryIssue());
        assertThrows(IllegalArgumentException.class, () -> versions.rollbackToVersion(2L, v.getId()));
        versions.rollbackToVersion(1L, v.getId());
        var g = graphs.load(1L);
        assertNotEquals(1L, g.getChapter().getEntryNodeId());
        assertEquals(g.getNodes().get(0).getId(), g.getChapter().getEntryNodeId());
        assertEquals(9, g.getEdges().size());
        assertTrue(checks.checkChapter(1L).isPassed());
        assertNull(versions.listVersions(1L).get(0).getSnapshotJson());
    }

    @Test
    void concurrentSnapshots() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> save = () -> versions.createSnapshot(1L, "", "测试", "test").getVersionNo();
            var a = pool.submit(save);
            var b = pool.submit(save);
            assertEquals(Set.of(3, 4), Set.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void deleteChapterCleansHistory() throws Exception {
        versions.createSnapshot(1L, "", "删除前", "test");
        writes.deleteChapter(1L);
        assertTrue(versions.listVersions(1L).isEmpty());
        assertTrue(graphs.listNodes(1L).isEmpty());
        assertEquals(5, graphs.load(2L).getEdges().size());
    }

    @Test
    void exportOptionsAndFormats() throws Exception {
        GraphVO g = graphs.load(1L);
        var root = new ObjectMapper().readTree(exports.export(g, "json"));
        assertEquals("N001", root.get("entryNode").asText());
        assertEquals("N006", root.at("/nodes/N003/options/2/next").asText());
        assertEquals("agility >= 15", root.at("/nodes/N003/options/2/condition").asText());
        assertEquals(9, exports.export(g, "csv").lines().count());
        assertTrue(exports.export(g, "lua").contains("has_item(\\\"compass\\\")"));
        assertThrows(IllegalArgumentException.class, () -> exports.export(g, "txt"));
    }

    @Test
    void entryMustBeUnique() throws Exception {
        var patch = new DialogueNode();
        patch.setNodeType("START");
        writes.updateNode(2L, patch);
        assertFalse(checks.checkChapter(1L).isPassed());
        assertNull(graphs.load(1L).getChapter().getEntryNodeId());
        assertEquals("", new ObjectMapper().readTree(exports.export(graphs.load(1L), "json")).get("entryNode").asText());
    }
}
