package com.dialogue.service;

import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 本机文件系统选择框服务：仅用于本机桌面使用时弹出系统原生文件夹 / 文件选择器，
 * 将用户选中的绝对路径回填到前端输入框。
 */
@Service
public class LocalPathPickerService {

    private static final int PICK_TIMEOUT_SECONDS = 120;
    private final AtomicReference<Process> activeProcess = new AtomicReference<>();

    public Map<String, Object> browse(String mode, String initialPath) throws Exception {
        String normalizedMode = "file".equalsIgnoreCase(mode) ? "file" : "directory";
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path startDir = resolveInitialDirectory(initialPath);

        if (os.contains("win")) {
            return browseWindows(normalizedMode, startDir);
        }
        if (os.contains("mac")) {
            return browseMac(normalizedMode);
        }
        throw new IllegalStateException("当前操作系统不支持弹出系统选择框，请手动输入路径");
    }

    private Path resolveInitialDirectory(String initialPath) {
        if (initialPath == null || initialPath.isBlank()) {
            return null;
        }
        try {
            Path p = Paths.get(initialPath.trim());
            if (Files.isDirectory(p)) {
                return p;
            }
            if (Files.isRegularFile(p) && p.getParent() != null && Files.isDirectory(p.getParent())) {
                return p.getParent();
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private Map<String, Object> browseWindows(String mode, Path startDir) throws Exception {
        String initDirLiteral = startDir == null ? "" : escapePsSingleQuote(startDir.toAbsolutePath().toString());
        StringBuilder ps = new StringBuilder();
        ps.append("$OutputEncoding = [Console]::OutputEncoding = [System.Text.Encoding]::UTF8;\n");
        ps.append("Add-Type -AssemblyName System.Windows.Forms;\n");
        ps.append("Add-Type -AssemblyName System.Drawing;\n");
        ps.append("[System.Windows.Forms.Application]::EnableVisualStyles();\n");
        ps.append("$owner = New-Object System.Windows.Forms.Form;\n");
        ps.append("$owner.Text = '选择路径';\n");
        ps.append("$owner.StartPosition = [System.Windows.Forms.FormStartPosition]::CenterScreen;\n");
        ps.append("$owner.FormBorderStyle = [System.Windows.Forms.FormBorderStyle]::None;\n");
        ps.append("$owner.Size = New-Object System.Drawing.Size(1, 1);\n");
        ps.append("$owner.Opacity = 0.0;\n");
        ps.append("$owner.TopMost = $true;\n");
        ps.append("$owner.ShowInTaskbar = $true;\n");
        ps.append("$owner.Show();\n");
        ps.append("$owner.BringToFront();\n");
        ps.append("$owner.Activate();\n");
        if ("file".equals(mode)) {
            ps.append("$dlg = New-Object System.Windows.Forms.OpenFileDialog;\n");
            ps.append("$dlg.Title = '选择外部剧情 JSON 或 CSV 文件';\n");
            ps.append("$dlg.Filter = 'JSON / CSV 文件 (*.json;*.csv)|*.json;*.csv|所有文件 (*.*)|*.*';\n");
            ps.append("$dlg.RestoreDirectory = $true;\n");
            if (!initDirLiteral.isEmpty()) {
                ps.append("$dlg.InitialDirectory = '").append(initDirLiteral).append("';\n");
            }
            ps.append("try {\n");
            ps.append("  if ($dlg.ShowDialog($owner) -eq [System.Windows.Forms.DialogResult]::OK) {\n");
            ps.append("    [Console]::Write($dlg.FileName);\n");
            ps.append("  }\n");
            ps.append("} finally { $owner.Close(); $owner.Dispose() }\n");
        } else {
            // 使用 OpenFileDialog 的现代资源管理器文件夹选择模式（带地址栏与快速访问），比旧版树形框更直观
            ps.append("$dlg = New-Object System.Windows.Forms.OpenFileDialog;\n");
            ps.append("$dlg.Title = '进入目标文件夹后点击“打开”即可选择该文件夹';\n");
            ps.append("$dlg.ValidateNames = $false;\n");
            ps.append("$dlg.CheckFileExists = $false;\n");
            ps.append("$dlg.CheckPathExists = $true;\n");
            ps.append("$dlg.FileName = '选择此文件夹';\n");
            ps.append("$dlg.RestoreDirectory = $true;\n");
            if (!initDirLiteral.isEmpty()) {
                ps.append("$dlg.InitialDirectory = '").append(initDirLiteral).append("';\n");
            }
            ps.append("try {\n");
            ps.append("  if ($dlg.ShowDialog($owner) -eq [System.Windows.Forms.DialogResult]::OK) {\n");
            ps.append("    $dir = [System.IO.Path]::GetDirectoryName($dlg.FileName);\n");
            ps.append("    if ($dir) { [Console]::Write($dir) }\n");
            ps.append("  }\n");
            ps.append("} finally { $owner.Close(); $owner.Dispose() }\n");
        }

        String encoded = Base64.getEncoder().encodeToString(ps.toString().getBytes(StandardCharsets.UTF_16LE));
        return runPickerCommand(
                List.of("powershell.exe", "-NoProfile", "-WindowStyle", "Hidden", "-STA", "-EncodedCommand", encoded),
                mode
        );
    }

    private Map<String, Object> browseMac(String mode) throws Exception {
        String appleScript = "file".equals(mode)
                ? "POSIX path of (choose file with prompt \"选择 JSON / CSV 文件\")"
                : "POSIX path of (choose folder with prompt \"选择剧情数据文件夹\")";
        return runPickerCommand(List.of("osascript", "-e", appleScript), mode);
    }

    private Map<String, Object> runPickerCommand(List<String> command, String mode) throws Exception {
        Process prev = activeProcess.getAndSet(null);
        if (prev != null && prev.isAlive()) {
            prev.destroyForcibly();
        }
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(false);
        Process process = pb.start();
        activeProcess.set(process);
        try {
            String stdout;
            try (InputStream in = process.getInputStream()) {
                stdout = readAllUtf8(in);
            }
            boolean finished = process.waitFor(PICK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException("系统选择框等待超时，请重试或手动输入路径");
            }
            String selected = stdout == null ? "" : stdout.trim();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("mode", mode);
            out.put("cancelled", selected.isEmpty());
            out.put("path", selected);
            return out;
        } finally {
            activeProcess.compareAndSet(process, null);
        }
    }

    private String readAllUtf8(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) {
            buf.write(chunk, 0, n);
        }
        return buf.toString(StandardCharsets.UTF_8);
    }

    private String escapePsSingleQuote(String s) {
        return s.replace("'", "''");
    }
}
