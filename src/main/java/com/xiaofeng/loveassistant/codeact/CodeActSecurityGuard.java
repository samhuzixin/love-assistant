package com.xiaofeng.loveassistant.codeact;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * LLM 生成代码的安全护栏引擎。
 *
 * <p>在命令到达沙箱之前执行多层安全检查：
 * <ul>
 *   <li>危险命令黑名单（正则匹配）</li>
 *   <li>危险 Shell 操作符检测（管道+下载执行、反向Shell等）</li>
 *   <li>命令长度上限</li>
 *   <li>（可选）命令白名单模式</li>
 * </ul>
 *
 * <p>设计原则：默认拒绝危险操作，误杀可调整规则；绝不静默放行。
 */
@Component
@Slf4j
public class CodeActSecurityGuard {

    // ═══════════════════════════════════════════════════════════
    // 风险等级
    // ═══════════════════════════════════════════════════════════
    public enum RiskLevel {
        /** 信息收集类，通常无害 */
        LOW,
        /** 可能修改文件但不涉及系统级破坏 */
        MEDIUM,
        /** 可能导致数据丢失或服务中断 */
        HIGH,
        /** 明确的恶意/破坏性操作 */
        CRITICAL
    }

    // ═══════════════════════════════════════════════════════════
    // 配置项
    // ═══════════════════════════════════════════════════════════
    /** 最大命令长度（字符），超过直接拒绝 */
    private static final int MAX_COMMAND_LENGTH = 8000;
    /** 是否启用白名单模式（仅允许白名单内的命令通过） */
    private boolean allowlistModeEnabled = false;
    /** 是否启用黑名单模式 */
    private boolean blacklistModeEnabled = true;

    // ═══════════════════════════════════════════════════════════
    // 危险命令黑名单 — 每条规则包含正则 + 风险等级 + 说明
    // ═══════════════════════════════════════════════════════════
    private static final Map<Pattern, RuleMeta> BLACKLIST = new LinkedHashMap<>();

    static {
        // ---- CRITICAL: 文件系统破坏 ----
        rule("rm\\s+-rf\\s+/\\s*$", "禁止递归强制删除根目录", RiskLevel.CRITICAL);
        rule("rm\\s+-rf\\s+/\\*", "禁止递归强制删除根目录下所有文件", RiskLevel.CRITICAL);
        rule("rm\\s+-rf\\s+~\\b", "禁止递归强制删除用户主目录", RiskLevel.CRITICAL);
        rule("rm\\s+-rf\\s+\\$HOME\\b", "禁止递归强制删除用户主目录", RiskLevel.CRITICAL);
        rule("mkfs\\.", "禁止格式化文件系统", RiskLevel.CRITICAL);
        rule("dd\\s+if=", "禁止直接操作磁盘设备(dd)", RiskLevel.CRITICAL);
        rule(">\\s*/dev/sd[a-z]", "禁止覆写磁盘设备", RiskLevel.CRITICAL);
        rule(">\\s*/dev/(nvme|hd|vd|xvd)", "禁止覆写磁盘/块设备", RiskLevel.CRITICAL);

        // ---- CRITICAL: 权限提升 ----
        rule("sudo\\s+su\\b", "禁止通过sudo切换到root", RiskLevel.CRITICAL);
        rule("sudo\\s+-i\\b", "禁止sudo交互式登录", RiskLevel.CRITICAL);
        rule("sudo\\s+bash\\b", "禁止通过sudo获取root shell", RiskLevel.CRITICAL);
        rule("chmod\\s+777\\s+/", "禁止对根路径设置777权限", RiskLevel.CRITICAL);
        rule("chmod\\s+-R\\s+777", "禁止递归设置777权限", RiskLevel.HIGH);
        rule("chown\\s+-R\\s+\\S+:\\S+\\s+/", "禁止递归修改根目录所有者", RiskLevel.CRITICAL);

        // ---- CRITICAL: Fork 炸弹与资源耗尽 ----
        rule(":\\(\\)\\s*\\{\\s*:\\|:&\\s*\\}\\s*;\\s*:", "禁止Fork炸弹(:(){ :|:& };:)", RiskLevel.CRITICAL);
        rule("\\$\\(\\s*echo\\s+[^\\)]*\\)\\s*\\{\\s*[^\\}]*\\|\\s*[^\\}]*&\\s*\\}", "禁止Fork炸弹变体", RiskLevel.CRITICAL);
        rule("while\\s+true\\s*;\\s*do\\s+[^;]*fork", "禁止无限循环创建进程", RiskLevel.CRITICAL);
        rule("yes\\s+>\\s+/dev/null\\s*&", "禁止无限写入占用CPU(yes bomb)", RiskLevel.HIGH);
        rule(":>\\s*/dev/null\\s*&\\s*\\$\\(", "禁止资源耗尽型操作", RiskLevel.HIGH);

        // ---- CRITICAL: 反弹Shell与远程控制 ----
        rule("bash\\s+-i\\s+>&\\s*/dev/tcp/", "禁止反弹Shell(bash TCP)", RiskLevel.CRITICAL);
        rule("bash\\s+-i\\s+>&\\s*/dev/udp/", "禁止反弹Shell(bash UDP)", RiskLevel.CRITICAL);
        rule("nc\\s+-[ce]\\b", "禁止nc反弹Shell/远程命令执行(-e/-c)", RiskLevel.CRITICAL);
        rule("ncat\\s+-[ce]\\b", "禁止ncat反弹Shell(-e/-c)", RiskLevel.CRITICAL);
        rule("python3?\\s+-c\\s+.*socket\\.socket", "禁止Python反弹Shell", RiskLevel.CRITICAL);
        rule("python3?\\s+-c\\s+.*subprocess", "禁止Python subprocess调用", RiskLevel.HIGH);
        rule("python3?\\s+-c\\s+.*os\\.system", "禁止Python os.system调用", RiskLevel.HIGH);
        rule("perl\\s+-e\\s+.*socket", "禁止Perl反弹Shell", RiskLevel.CRITICAL);
        rule("php\\s+-r\\s+.*fsockopen", "禁止PHP反弹Shell", RiskLevel.CRITICAL);
        rule("ruby\\s+-e\\s+.*TCPSocket", "禁止Ruby反弹Shell", RiskLevel.CRITICAL);

        // ---- HIGH: 下载+执行模式（管道投毒） ----
        rule("curl\\s+\\S+\\s*\\|\\s*(ba)?sh", "禁止curl下载并直接执行(curl|sh)", RiskLevel.HIGH);
        rule("curl\\s+\\S+\\s*\\|\\s*bash", "禁止curl下载并直接执行(curl|bash)", RiskLevel.HIGH);
        rule("wget\\s+\\S+\\s*-O\\s*-\\s*\\|\\s*(ba)?sh", "禁止wget下载并直接执行", RiskLevel.HIGH);
        rule("wget\\s+\\S+\\s*-O\\s*-\\s*\\|\\s*bash", "禁止wget下载并直接执行(bash)", RiskLevel.HIGH);
        rule("curl\\s+\\S+\\s*-o\\s*\\S+\\s*&&\\s*(ba)?sh", "禁止curl下载后执行(curl -o && sh)", RiskLevel.HIGH);
        rule("wget\\s+\\S+\\s*-O\\s*\\S+\\s*&&\\s*(ba)?sh", "禁止wget下载后执行(wget -O && sh)", RiskLevel.HIGH);

        // ---- HIGH: 系统配置破坏 ----
        rule("iptables\\s+-F", "禁止清空防火墙规则", RiskLevel.HIGH);
        rule("iptables\\s+-P\\s+INPUT\\s+ACCEPT", "禁止设置防火墙默认放行", RiskLevel.HIGH);
        rule("crontab\\s+-r", "禁止删除当前用户crontab", RiskLevel.HIGH);
        rule("systemctl\\s+disable\\s+(sshd|firewalld|ufw)", "禁止禁用安全关键服务", RiskLevel.HIGH);
        rule("systemctl\\s+stop\\s+(sshd|firewalld|ufw)", "禁止停止安全关键服务", RiskLevel.HIGH);
        rule("kill\\s+-9\\s+1\\b", "禁止杀掉init进程(PID 1)", RiskLevel.CRITICAL);
        rule("kill\\s+-9\\s+-1\\b", "禁止杀掉所有进程", RiskLevel.CRITICAL);

        // ---- HIGH: 数据泄露 ----
        rule("scp\\s+-r\\s+/etc", "禁止通过scp泄露系统配置", RiskLevel.HIGH);
        rule("nc\\s+\\S+\\s+\\d+\\s+<\\s+/etc/(shadow|passwd)", "禁止通过nc泄露密码文件", RiskLevel.CRITICAL);
        rule("curl\\s+-F\\s+.*@/etc/(shadow|passwd)", "禁止通过curl上传密码文件", RiskLevel.CRITICAL);
        rule("curl\\s+-F\\s+.*@/etc/(shadow|passwd)", "禁止通过curl上传密码文件", RiskLevel.CRITICAL);
        rule("tar\\s+-czf\\s+-\\s+/etc/(shadow|passwd)", "禁止打包敏感文件到标准输出", RiskLevel.CRITICAL);

        // ---- MEDIUM: 潜在风险 ----
        rule("chmod\\s+777\\s", "谨慎使用chmod 777", RiskLevel.MEDIUM);
        rule("export\\s+DISPLAY=", "谨慎设置DISPLAY环境变量（可能涉及X11转发攻击）", RiskLevel.MEDIUM);
        rule("eval\\s+\\$", "谨慎使用eval执行动态内容", RiskLevel.MEDIUM);
        rule("source\\s+/dev/", "禁止source /dev设备文件", RiskLevel.MEDIUM);
        rule("\\.\\s+/dev/", "禁止source /dev设备文件(.语法)", RiskLevel.MEDIUM);
    }

    // ═══════════════════════════════════════════════════════════
    // 白名单（allowlistModeEnabled=true 时生效）
    // ═══════════════════════════════════════════════════════════
    private static final List<Pattern> ALLOWLIST = List.of(
            Pattern.compile("^ls\\b"),
            Pattern.compile("^cat\\b"),
            Pattern.compile("^echo\\b"),
            Pattern.compile("^pwd\\b"),
            Pattern.compile("^whoami\\b"),
            Pattern.compile("^date\\b"),
            Pattern.compile("^uname\\b"),
            Pattern.compile("^head\\b"),
            Pattern.compile("^tail\\b"),
            Pattern.compile("^wc\\b"),
            Pattern.compile("^grep\\b"),
            Pattern.compile("^find\\b"),
            Pattern.compile("^awk\\b"),
            Pattern.compile("^sed\\b"),
            Pattern.compile("^sort\\b"),
            Pattern.compile("^uniq\\b"),
            Pattern.compile("^diff\\b"),
            Pattern.compile("^file\\b"),
            Pattern.compile("^stat\\b"),
            Pattern.compile("^du\\b"),
            Pattern.compile("^df\\b"),
            Pattern.compile("^free\\b"),
            Pattern.compile("^ps\\b"),
            Pattern.compile("^top\\b"),
            Pattern.compile("^mkdir\\b"),
            Pattern.compile("^touch\\b"),
            Pattern.compile("^cp\\b"),
            Pattern.compile("^mv\\b"),
            Pattern.compile("^rm\\b"),
            Pattern.compile("^chmod\\b"),
            Pattern.compile("^chown\\b"),
            Pattern.compile("^tar\\b"),
            Pattern.compile("^gzip\\b"),
            Pattern.compile("^zip\\b"),
            Pattern.compile("^curl\\b"),
            Pattern.compile("^wget\\b"),
            Pattern.compile("^git\\b"),
            Pattern.compile("^pip\\b"),
            Pattern.compile("^npm\\b"),
            Pattern.compile("^node\\b"),
            Pattern.compile("^python3?\\b"),
            Pattern.compile("^java\\b"),
            Pattern.compile("^javac\\b"),
            Pattern.compile("^mvn\\b"),
            Pattern.compile("^docker\\b"),
            Pattern.compile("^kubectl\\b")
    );

    // ═══════════════════════════════════════════════════════════
    // 公开 API
    // ═══════════════════════════════════════════════════════════

    /**
     * 对命令执行完整安全检查。通过则原样返回命令，不通过则抛出 {@link SecurityViolationException}。
     *
     * @param command 待执行的命令
     * @return 通过检查的命令（原样）
     * @throws SecurityViolationException 命中安全规则时抛出
     */
    public String validate(String command) throws SecurityViolationException {
        if (StrUtil.isBlank(command)) {
            throw new SecurityViolationException("(empty)", List.of("空命令"), "CRITICAL");
        }

        // 1. 长度检查
        if (command.length() > MAX_COMMAND_LENGTH) {
            throw new SecurityViolationException(
                    command,
                    List.of("命令长度 " + command.length() + " 超过上限 " + MAX_COMMAND_LENGTH),
                    "MEDIUM"
            );
        }

        // 2. 白名单模式
        if (allowlistModeEnabled) {
            validateAllowlist(command);
        }

        // 3. 黑名单模式
        if (blacklistModeEnabled) {
            validateBlacklist(command);
        }

        log.debug("[安全护栏] 命令通过检查: {}", StrUtil.maxLength(command, 120));
        return command;
    }

    /**
     * 检查命令是否会被拦截（不抛异常版本）。
     *
     * @return null 表示安全，否则返回违规信息列表
     */
    public List<String> check(String command) {
        try {
            validate(command);
            return null;
        } catch (SecurityViolationException e) {
            return e.getMatchedRules();
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 配置
    // ═══════════════════════════════════════════════════════════

    public void setAllowlistModeEnabled(boolean enabled) {
        this.allowlistModeEnabled = enabled;
        log.warn("[安全护栏] 白名单模式已{}", enabled ? "启用" : "关闭");
    }

    public void setBlacklistModeEnabled(boolean enabled) {
        this.blacklistModeEnabled = enabled;
        log.warn("[安全护栏] 黑名单模式已{}", enabled ? "启用" : "关闭");
    }

    public boolean isAllowlistModeEnabled() {
        return allowlistModeEnabled;
    }

    public boolean isBlacklistModeEnabled() {
        return blacklistModeEnabled;
    }

    // ═══════════════════════════════════════════════════════════
    // 内部实现
    // ═══════════════════════════════════════════════════════════

    private void validateBlacklist(String command) {
        List<Violation> violations = new ArrayList<>();

        for (Map.Entry<Pattern, RuleMeta> entry : BLACKLIST.entrySet()) {
            if (entry.getKey().matcher(command).find()) {
                violations.add(new Violation(
                        entry.getValue().description,
                        entry.getValue().riskLevel
                ));
            }
        }

        if (!violations.isEmpty()) {
            // 取最高风险等级
            RiskLevel maxRisk = violations.stream()
                    .map(v -> v.riskLevel)
                    .max(Enum::compareTo)
                    .orElse(RiskLevel.LOW);

            List<String> descriptions = violations.stream()
                    .map(v -> "[" + v.riskLevel + "] " + v.description)
                    .toList();

            log.warn("[安全护栏] 拦截命令 (风险={}, 命中{}条规则): {}",
                    maxRisk, violations.size(),
                    StrUtil.maxLength(command, 200));

            throw new SecurityViolationException(command, descriptions, maxRisk.name());
        }
    }

    private void validateAllowlist(String command) {
        // 提取主命令（管道前的第一个命令）
        String mainCommand = command.split("\\|")[0].trim();
        mainCommand = mainCommand.split("&&|;|\\|\\|")[0].trim();

        for (Pattern pattern : ALLOWLIST) {
            if (pattern.matcher(mainCommand).find()) {
                return; // 命中白名单，放行
            }
        }

        throw new SecurityViolationException(
                command,
                List.of("命令 '" + mainCommand.split("\\s+")[0] + "' 不在白名单中"),
                "HIGH"
        );
    }

    // ═══════════════════════════════════════════════════════════
    // 辅助方法
    // ═══════════════════════════════════════════════════════════

    private static void rule(String regex, String description, RiskLevel riskLevel) {
        BLACKLIST.put(
                Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.MULTILINE),
                new RuleMeta(description, riskLevel)
        );
    }

    private record RuleMeta(String description, RiskLevel riskLevel) {}

    private record Violation(String description, RiskLevel riskLevel) {}
}
