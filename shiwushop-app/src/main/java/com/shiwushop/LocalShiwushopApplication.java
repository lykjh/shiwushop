package com.shiwushop;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;

/** Windows IDEA 本地入口；每次预检通过后才启动本次应用。 */
public class LocalShiwushopApplication {

    public static void main(String[] args) throws IOException, InterruptedException {
        var process = new ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass",
                "-File", "deploy/local/start-local.ps1")
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String runtimeConfig = null;
        try (var output = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = output.readLine()) != null) {
                if (!line.startsWith("SHIWUSHOP_RUNTIME_CONFIG=")) {
                    System.out.println(line);
                    continue;
                }
                runtimeConfig = line.substring("SHIWUSHOP_RUNTIME_CONFIG=".length());
            }
        }
        int exit = process.waitFor();
        if (exit != 0 || runtimeConfig == null || runtimeConfig.isBlank())
            throw new IllegalStateException("本地 Docker 依赖或 RocketMQ 预检失败，应用未启动；请查看上方预检输出");

        // Also redirect the base document's import; never load an unrelated local-data file.
        System.setProperty("SHOP_LOCAL_CONFIG_PATH", runtimeConfig);
        String[] verified = Arrays.copyOf(args, args.length + 4);
        verified[args.length] = "--spring.profiles.active=verifyCode,docker-local";
        verified[args.length + 1] = "--spring.config.import=" + Path.of(runtimeConfig).toUri();
        verified[args.length + 2] = "--shop.shipment.rocket-name-server=localhost:29876";
        verified[args.length + 3] = "--shop.shipment.rocket-preflight-verified=true";
        ShiwushopApplication.main(verified);
    }
}
