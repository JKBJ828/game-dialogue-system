package com.dialogue.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dialogue.common.Result;
import com.dialogue.entity.GameCharacter;
import com.dialogue.mapper.CharacterNetworkMapper;
import com.dialogue.mapper.GameCharacterMapper;
import com.dialogue.mapper.ProjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CharacterNetworkService {
    public record Point(Long id, Double x, Double y) {}
    public record Link(Long from, Long to, Integer color, String label, String direction) {
        public Link {
            // 旧版关系没有指定起点，按双向关系显示。
            if (direction == null) direction = "double";
        }
    }
    public record Graph(long revision, List<Point> nodes, List<Link> edges) {}

    private final CharacterNetworkMapper networks;
    private final GameCharacterMapper characters;
    private final ProjectMapper projects;
    private final ObjectMapper json;

    public Graph load(long project) {
        Assert.isTrue(projects.selectById(project) != null, "项目不存在");
        String stored = networks.find(project);
        if (stored == null) return new Graph(0, List.of(), List.of());
        try {
            return json.readValue(stored, Graph.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("读取关系网失败", e);
        }
    }

    private void store(long project, Graph graph) {
        try {
            networks.store(project, json.writeValueAsString(graph));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("保存关系网失败", e);
        }
    }

    private static boolean coordinate(Double n) {
        return n != null && Math.abs(n) <= 1000000;
    }

    @Transactional
    public Result<Long> save(long project, Graph next) {
        projects.requireForWrite(project);
        long revision = load(project).revision();
        if (next.revision() != revision) return Result.fail(409, "关系网已在其他页面更新，请重新加载");
        Assert.isTrue(next.nodes() != null && next.edges() != null, "关系网数据不完整");
        Set<Long> members = characters.selectList(new LambdaQueryWrapper<GameCharacter>()
                .select(GameCharacter::getId).eq(GameCharacter::getProjectId, project))
                .stream().map(GameCharacter::getId).collect(Collectors.toSet());
        Set<Long> ids = new HashSet<>();
        for (Point p : next.nodes()) {
            Assert.isTrue(p != null && members.contains(p.id()) && ids.add(p.id()), "角色已删除、重复或不属于当前项目");
            Assert.isTrue(coordinate(p.x()) && coordinate(p.y()), "角色坐标无效");
        }
        // 单箭头占用一个方向，双箭头同时占用两个方向。
        record Direction(Long from, Long to) {}
        Set<Direction> occupied = new HashSet<>();
        for (Link e : next.edges()) {
            Assert.isTrue(e != null && ids.contains(e.from()) && ids.contains(e.to()), "连线两端必须在画布中");
            Assert.isTrue(!e.from().equals(e.to()), "不允许自连");
            Assert.isTrue(e.color() != null && e.color() >= 0 && e.color() < 6, "请选择预设颜色");
            Assert.isTrue("single".equals(e.direction()) || "double".equals(e.direction()), "关系箭头类型无效");
            Assert.isTrue(occupied.add(new Direction(e.from(), e.to()))
                    && ("single".equals(e.direction()) || occupied.add(new Direction(e.to(), e.from()))),
                    "同方向只能有一条单箭头，双箭头不能与其他连线共存");
            Assert.isTrue(e.label() == null || e.label().length() <= 24, "关系名最多24个字符");
        }
        store(project, new Graph(revision + 1, next.nodes(), next.edges()));
        return Result.ok(revision + 1);
    }

    // 仅删除角色库原档时调用，画布移除不触碰角色库。
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteCharacter(long id) {
        GameCharacter card = characters.selectById(id);
        if (card == null) return;
        long project = card.getProjectId();
        projects.requireForWrite(project);
        Graph g = load(project);
        List<Point> remaining = g.nodes().stream().filter(p -> p.id() != id).toList();
        if (remaining.size() != g.nodes().size()) {
            store(project, new Graph(g.revision() + 1, remaining,
                    g.edges().stream().filter(e -> e.from() != id && e.to() != id).toList()));
        }
        characters.deleteById(id);
    }
}
