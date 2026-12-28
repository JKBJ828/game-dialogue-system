package com.dialogue.service;

import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Stream;

/**
 * 纯 Java NIO 本机目录浏览服务（只读）：
 * 供前端网页内置目录选择弹窗列出本机盘符、子文件夹及 JSON/CSV 文件，无需启动任何系统命令行。
 */
@Service
public class LocalPathPickerService {

    public Map<String, Object> listDirectory(String rawPath) {
        List<String> roots = listRoots();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("roots", roots);

        if (rawPath == null || rawPath.isBlank()) {
            List<Map<String, Object>> entries = new ArrayList<>();
            for (String root : roots) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", root);
                item.put("path", root);
                item.put("isDirectory", true);
                item.put("size", 0L);
                entries.add(item);
            }
            result.put("currentPath", "");
            result.put("parentPath", null);
            result.put("entries", entries);
            return result;
        }

        Path target;
        try {
            target = Paths.get(rawPath.trim()).toAbsolutePath().normalize();
        } catch (Exception e) {
            throw new IllegalArgumentException("无效的路径格式: " + rawPath);
        }
        if (Files.isRegularFile(target) && target.getParent() != null) {
            target = target.getParent();
        }
        if (!Files.exists(target) || !Files.isDirectory(target)) {
            throw new IllegalArgumentException("目录不存在: " + target);
        }

        Path parent = target.getParent();
        List<Map<String, Object>> dirs = new ArrayList<>();
        List<Map<String, Object>> files = new ArrayList<>();

        try (Stream<Path> stream = Files.list(target)) {
            stream.forEach(p -> {
                try {
                    if (Files.isHidden(p)) {
                        return;
                    }
                    String name = p.getFileName() == null ? p.toString() : p.getFileName().toString();
                    if (Files.isDirectory(p)) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("name", name);
                        item.put("path", p.toAbsolutePath().toString());
                        item.put("isDirectory", true);
                        item.put("size", 0L);
                        dirs.add(item);
                    } else if (Files.isRegularFile(p) && isSupportedDataFile(name)) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("name", name);
                        item.put("path", p.toAbsolutePath().toString());
                        item.put("isDirectory", false);
                        item.put("size", Files.size(p));
                        files.add(item);
                    }
                } catch (Exception ignored) {
                    // 跳过无权限或系统受保护条目
                }
            });
        } catch (Exception e) {
            throw new IllegalArgumentException("无法读取该目录: " + target);
        }

        Comparator<Map<String, Object>> byName = Comparator.comparing(
                m -> String.valueOf(m.get("name")).toLowerCase(Locale.ROOT)
        );
        dirs.sort(byName);
        files.sort(byName);

        List<Map<String, Object>> entries = new ArrayList<>(dirs.size() + files.size());
        entries.addAll(dirs);
        entries.addAll(files);

        result.put("currentPath", target.toString());
        result.put("parentPath", parent == null ? "" : parent.toString());
        result.put("entries", entries);
        return result;
    }

    private List<String> listRoots() {
        File[] fsRoots = File.listRoots();
        List<String> out = new ArrayList<>();
        if (fsRoots != null) {
            for (File f : fsRoots) {
                if (f.exists()) {
                    out.add(f.getAbsolutePath());
                }
            }
        }
        return out;
    }

    private boolean isSupportedDataFile(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".json") || lower.endsWith(".csv");
    }
}
