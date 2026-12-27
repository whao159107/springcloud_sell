package com.imooc.order.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * 容错配置项（对应课程 10-5 的 hystrix.command.* 配置）。
 *
 * <p>课程配置示例：</p>
 * <pre>
 * hystrix:
 *   command:
 *     default:
 *       execution:
 *         isolation:
 *           thread:
 *             timeoutInMilliseconds: 1000
 *     getProductInfoList:
 *       execution:
 *         isolation:
 *           thread:
 *             timeoutInMilliseconds: 3000
 * </pre>
 */
@Data
@Component
@ConfigurationProperties(prefix = "hystrix")
public class HystrixProperties {

    private Map<String, Command> command = new HashMap<>();

    public Long resolveTimeoutInMilliseconds(String commandKey) {
        Long commandTimeout = getTimeout(commandKey);
        if (commandTimeout != null) {
            return commandTimeout;
        }
        Long defaultTimeout = getTimeout("default");
        return defaultTimeout != null ? defaultTimeout : 1000L;
    }

    private Long getTimeout(String commandKey) {
        Command cmd = command.get(commandKey);
        if (cmd == null || cmd.getExecution() == null
                || cmd.getExecution().getIsolation() == null
                || cmd.getExecution().getIsolation().getThread() == null) {
            return null;
        }
        return cmd.getExecution().getIsolation().getThread().getTimeoutInMilliseconds();
    }

    @Data
    public static class Command {
        private Execution execution = new Execution();
    }

    @Data
    public static class Execution {
        private Isolation isolation = new Isolation();
    }

    @Data
    public static class Isolation {
        private ThreadProps thread = new ThreadProps();
    }

    @Data
    public static class ThreadProps {
        private Long timeoutInMilliseconds;
    }
}
