package com.xiaofeng.loveassistant.codeact;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 安全沙箱客户端 —— 装饰器模式包装原始沙箱客户端。
 *
 * <p>调用链：LLM 生成命令 → {@link CodeActSecurityGuard} 安全校验 → 原始沙箱执行 → 返回结果。
 *
 * <p>架构位置：在 {@link com.xiaofeng.loveassistant.Tool.TerminalOperationTool}
 * 和实际 HTTP 沙箱之间插入安全层，对调用方透明。
 */
@Component
@Slf4j
public class SecureCodeActSandboxClient implements CodeActSandboxClient {

    private final CodeActSandboxClient delegate;
    private final CodeActSecurityGuard securityGuard;

    /**
     * 通过 @Qualifier 注入原始的 HTTP 沙箱客户端，避免自身实现 CodeActSandboxClient 导致的循环依赖。
     */
    public SecureCodeActSandboxClient(@Qualifier("httpCodeActSandboxClient") CodeActSandboxClient delegate,
                                      CodeActSecurityGuard securityGuard) {
        this.delegate = delegate;
        this.securityGuard = securityGuard;
    }

    @Override
    public CodeActSandboxResult execute(String command) {
        // ===== 护栏拦截 =====
        try {
            securityGuard.validate(command);
        } catch (SecurityViolationException e) {
            log.warn("[安全护栏] 已拦截危险命令 (风险等级={}, 命中规则数={})",
                    e.getRiskLevel(), e.getMatchedRules().size());
            return new CodeActSandboxResult(
                    -1,
                    "",
                    e.getMessage()
            );
        }

        // ===== 通过检查，转发到实际沙箱 =====
        log.info("[安全护栏] 命令验证通过，转发至沙箱执行");
        return delegate.execute(command);
    }
}
