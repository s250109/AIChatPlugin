
package com.wabihari.aichatbot;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class AIChatbotPlugin extends JavaPlugin implements Listener {

    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.legacyAmpersand();

    private final Map<UUID, Long> lastUse = new ConcurrentHashMap<>();
    private final Map<UUID, String> pendingSecretInput = new ConcurrentHashMap<>();

    private HttpClient httpClient;
    private AIMapGenerator aiMapGenerator;
    private AIMusicGenerator aiMusicGenerator;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        rebuildHttpClient();

        aiMapGenerator = new AIMapGenerator(this);
        aiMusicGenerator = new AIMusicGenerator(this);

        getLogger().info("AIChatbotPlugin enabled!");
    }

    private void rebuildHttpClient() {
        int timeout = Math.max(
                5,
                getConfig().getInt("ai.request-timeout-seconds", 30)
        );

        httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeout))
                .build();
    }

    // ==========================================
    // AI CONFIGURATION COMMAND
    // ==========================================

    private boolean handleAIConfig(CommandSender sender, String[] args) {

        if (!sender.hasPermission("aichatbot.admin")) {
            sender.sendMessage("§cYou don't have permission!");
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("status")) {
            sender.sendMessage("§6===== AIChatbot Status =====");
            sender.sendMessage("§7AI: " +
                    getConfig().getBoolean("ai.enabled", true));
            sender.sendMessage("§7AI Map: " +
                    getConfig().getBoolean("aimap.enabled", true));
            sender.sendMessage("§7AI Music: " +
                    getConfig().getBoolean("aimusic.enabled", true));
            sender.sendMessage("§7Groq key: " +
                    configured("ai.api-key"));
            sender.sendMessage("§7Cloudflare token: " +
                    (isConfigured("aimap.cloudflare.api-token")
                            || isConfigured("aimusic.cloudflare.api-token")
                            ? "§aConfigured" : "§cNot configured"));
            sender.sendMessage("§7Cloudflare Account ID: " +
                    (isConfigured("aimap.cloudflare.account-id")
                            ? "§aConfigured" : "§cNot configured"));
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("cancel")) {
            if (sender instanceof Player player) {
                pendingSecretInput.remove(player.getUniqueId());
                player.sendMessage("§eSecret input cancelled.");
            }
            return true;
        }

        if (args.length == 2 &&
                (args[0].equalsIgnoreCase("ai")
                        || args[0].equalsIgnoreCase("aimap")
                        || args[0].equalsIgnoreCase("aimusic"))) {

            if (!args[1].equalsIgnoreCase("on")
                    && !args[1].equalsIgnoreCase("off")) {
                sender.sendMessage("§cUse on or off.");
                return true;
            }

            String feature = args[0].toLowerCase();
            boolean enabled = args[1].equalsIgnoreCase("on");

            getConfig().set(feature + ".enabled", enabled);
            saveConfig();

            sender.sendMessage("§a" + feature + " is now " +
                    (enabled ? "enabled." : "disabled."));

            return true;
        }

        // API keys: enter them in the next chat message
        if (args.length == 2 && args[1].equalsIgnoreCase("setkey")
                && (args[0].equalsIgnoreCase("groq")
                || args[0].equalsIgnoreCase("cloudflare"))) {

            if (!(sender instanceof Player player)) {
                sender.sendMessage(
                        "§cEnter API keys in-game or configure config.yml."
                );
                return true;
            }

            pendingSecretInput.put(
                    player.getUniqueId(),
                    args[0].toLowerCase()
            );

            player.sendMessage("§eEnter your API key in your next chat message.");
            player.sendMessage("§cYour message will be hidden from public chat.");
            player.sendMessage("§cUse /aiconfig cancel to cancel.");

            return true;
        }

        // Cloudflare Account ID
        if (args.length == 3
                && args[0].equalsIgnoreCase("cloudflare")
                && args[1].equalsIgnoreCase("setaccount")) {

            String accountId = args[2].trim();

            if (accountId.isEmpty()) {
                sender.sendMessage("§cAccount ID cannot be empty.");
                return true;
            }

            getConfig().set(
                    "aimap.cloudflare.account-id", accountId);
            getConfig().set(
                    "aimusic.cloudflare.account-id", accountId);

            saveConfig();

            sender.sendMessage("§aCloudflare Account ID saved!");
            return true;
        }

        // Model configuration
        if (args.length >= 3 && args[1].equalsIgnoreCase("setmodel")) {

            String model = String.join(
                    " ",
                    Arrays.copyOfRange(args, 2, args.length)
            ).trim();

            if (model.isEmpty()) {
                sender.sendMessage("§cModel cannot be empty.");
                return true;
            }

            if (args[0].equalsIgnoreCase("groq")) {
                getConfig().set("ai.model", model);
            } else if (args[0].equalsIgnoreCase("cloudflare")) {
                getConfig().set("aimap.cloudflare.model", model);
                getConfig().set("aimusic.cloudflare.model", model);
            } else {
                sender.sendMessage("§cUse groq or cloudflare.");
                return true;
            }

            saveConfig();

            sender.sendMessage("§aModel saved!");
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            rebuildHttpClient();

            sender.sendMessage("§aConfiguration reloaded!");
            return true;
        }

        sender.sendMessage("§6===== AIChatbot Commands =====");
        sender.sendMessage("§e/aiconfig status");
        sender.sendMessage("§e/aiconfig ai on/off");
        sender.sendMessage("§e/aiconfig aimap on/off");
        sender.sendMessage("§e/aiconfig aimusic on/off");
        sender.sendMessage("§e/aiconfig groq setkey");
        sender.sendMessage("§e/aiconfig groq setmodel <model>");
        sender.sendMessage("§e/aiconfig cloudflare setkey");
        sender.sendMessage("§e/aiconfig cloudflare setaccount <id>");
        sender.sendMessage("§e/aiconfig cloudflare setmodel <model>");
        sender.sendMessage("§e/aiconfig cancel");
        sender.sendMessage("§e/aiconfig reload");

        return true;
    }

    private boolean isConfigured(String path) {
        String value = getConfig().getString(path, "");
        return value != null && !value.isBlank();
    }

    private String configured(String path) {
        return isConfigured(path)
                ? "§aConfigured"
                : "§cNot configured";
    }

    // ==========================================
    // SECRET CHAT INPUT
    // ==========================================

    @org.bukkit.event.EventHandler
    public void onSecretChat(
            org.bukkit.event.player.AsyncPlayerChatEvent event) {

        UUID playerId = event.getPlayer().getUniqueId();

        String provider = pendingSecretInput.remove(playerId);

        if (provider == null) {
            return;
        }

        event.setCancelled(true);

        String secret = event.getMessage().trim();

        if (secret.isEmpty()) {
            event.getPlayer().sendMessage(
                    "§cEmpty input. Nothing was saved."
            );
            return;
        }

        Bukkit.getScheduler().runTask(this, () -> {

            if (provider.equals("groq")) {
                getConfig().set("ai.api-key", secret);
            } else {
                getConfig().set(
                        "aimap.cloudflare.api-token", secret);
                getConfig().set(
                        "aimusic.cloudflare.api-token", secret);
            }

            saveConfig();

            Player player = Bukkit.getPlayer(playerId);

            if (player != null) {
                player.sendMessage(
                        "§a" + provider + " API key saved!"
                );
            }
        });
    }

    // ==========================================
    // TAB COMPLETION
    // ==========================================

    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] args) {

        if (!command.getName().equalsIgnoreCase("aiconfig")
                || !sender.hasPermission("aichatbot.admin")) {
            return List.of();
        }

        List<String> suggestions = new ArrayList<>();

        if (args.length == 1) {

            suggestions.addAll(List.of(
                    "ai",
                    "aimap",
                    "aimusic",
                    "status",
                    "reload",
                    "groq",
                    "cloudflare",
                    "cancel"
            ));

        } else if (args.length == 2) {

            switch (args[0].toLowerCase()) {

                case "ai", "aimap", "aimusic" ->
                        suggestions.addAll(List.of("on", "off"));

                case "groq" ->
                        suggestions.addAll(List.of(
                                "setkey",
                                "setmodel"
                        ));

                case "cloudflare" ->
                        suggestions.addAll(List.of(
                                "setkey",
                                "setaccount",
                                "setmodel"
                        ));

                default -> {
                }
            }
        }

        String current = args[args.length - 1].toLowerCase();

        return suggestions.stream()
                .filter(s -> s.toLowerCase().startsWith(current))
                .toList();
    }

    // ==========================================
    // COMMAND HANDLER
    // ==========================================

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args) {

        if (command.getName().equalsIgnoreCase("aiconfig")) {
            return handleAIConfig(sender, args);
        }

        // AIMUSIC
        if (command.getName().equalsIgnoreCase("aimusic")) {

            if (!sender.hasPermission("aichatbot.music")) {
                sender.sendMessage("§cYou don't have permission!");
                return true;
            }

            if (!(sender instanceof Player player)) {
                sender.sendMessage(
                        "This command can only be used in-game."
                );
                return true;
            }

            if (!getConfig().getBoolean("aimusic.enabled", true)) {
                player.sendMessage(
                        "§cMusic generation is disabled."
                );
                return true;
            }

            if (args.length == 0) {
                player.sendMessage(
                        "§eUsage: /aimusic <description>"
                );
                return true;
            }

            int cooldown = Math.max(
                    0,
                    getConfig().getInt(
                            "aimusic.cooldown-seconds", 60
                    )
            );

            long now = System.currentTimeMillis();

            long previous = lastUse.getOrDefault(
                    player.getUniqueId(), 0L
            );

            long remaining = cooldown -
                    ((now - previous) / 1000L);

            if (remaining > 0) {
                player.sendMessage(
                        "§cPlease wait " + remaining
                                + " seconds before generating music again."
                );
                return true;
            }

            lastUse.put(player.getUniqueId(), now);

            String prompt = String.join(" ", args).trim();

            player.sendMessage(
                    "§aGenerating your music! Please wait..."
            );

            aiMusicGenerator.generate(player, prompt);
            return true;
        }

        // AIMAP
        if (command.getName().equalsIgnoreCase("aimap")) {

            if (!sender.hasPermission("aichatbot.map")) {
                sender.sendMessage("§cYou don't have permission!");
                return true;
            }

            if (!(sender instanceof Player player)) {
                sender.sendMessage(
                        "This command can only be used in-game."
                );
                return true;
            }

            if (!getConfig().getBoolean("aimap.enabled", true)) {
                player.sendMessage(
                        "§cAI Map generation is disabled."
                );
                return true;
            }

            if (args.length == 0) {
                player.sendMessage(
                        "§eUsage: /aimap <description>"
                );
                return true;
            }

            String prompt = String.join(" ", args).trim();

            player.sendMessage(
                    "§aYour image is being generated! Please wait..."
            );

            aiMapGenerator.generate(player, prompt);
            return true;
        }

        // AI CHAT
        if (command.getName().equalsIgnoreCase("ai")) {

            if (args.length == 1
                    && args[0].equalsIgnoreCase("reload")
                    && sender.hasPermission("aichatbot.admin")) {

                reloadConfig();
                rebuildHttpClient();

                sender.sendMessage(
                        "§aConfiguration reloaded!"
                );
                return true;
            }

            if (!sender.hasPermission("aichatbot.use")) {
                sendConfigured(
                        sender,
                        "messages.no-permission",
                        "&cYou don't have permission."
                );
                return true;
            }

            if (!getConfig().getBoolean("ai.enabled", true)) {
                sender.sendMessage(
                        "§cAI Chat is disabled."
                );
                return true;
            }

            if (args.length == 0) {
                sendConfigured(
                        sender,
                        "messages.usage",
                        "&eUse: /ai <chat>"
                );
                return true;
            }

            if (!(sender instanceof Player player)) {
                sender.sendMessage(
                        "This command can only be used in-game."
                );
                return true;
            }

            int cooldown = Math.max(
                    0,
                    getConfig().getInt(
                            "ai.cooldown-seconds", 3
                    )
            );

            long now = System.currentTimeMillis();

            long previous = lastUse.getOrDefault(
                    player.getUniqueId(), 0L
            );

            long remaining = cooldown -
                    ((now - previous) / 1000L);

            if (remaining > 0) {
                sendConfigured(
                        player,
                        "messages.cooldown",
                        "&cPlease wait {seconds} seconds.",
                        "{seconds}",
                        Long.toString(remaining)
                );
                return true;
            }

            lastUse.put(player.getUniqueId(), now);

            String prompt = String.join(" ", args).trim();

            sendConfigured(
                    player,
                    "messages.thinking",
                    "&7AI is thinking..."
            );

            Bukkit.getScheduler().runTaskAsynchronously(
                    this,
                    () -> askOllama(
                            player.getUniqueId(),
                            player.getName(),
                            prompt
                    )
            );

            return true;
        }

        return false;
    }

    // ==========================================
    // AI CHAT REQUEST
    // ==========================================

    private void askOllama(
            UUID playerId,
            String playerName,
            String prompt) {

        try {
            FileConfiguration config = getConfig();

            String baseUrl = config.getString(
                    "ai.base-url",
                    "https://api.groq.com/openai/v1"
            ).trim().replaceAll("/+$", "");

            String model = config.getString(
                    "ai.model",
                    "llama-3.3-70b-versatile"
            );

            String systemPrompt = config.getString(
                    "ai.system-prompt",
                    "You are a helpful assistant."
            );

            int maxTokens = Math.max(
                    1,
                    config.getInt("ai.max-tokens", 300)
            );

            JsonObject body = new JsonObject();

            body.addProperty("model", model);
            body.addProperty("stream", false);
            body.addProperty(
                    "max_completion_tokens", maxTokens
            );

            JsonArray messages = new JsonArray();

            JsonObject system = new JsonObject();
            system.addProperty("role", "system");
            system.addProperty("content", systemPrompt);
            messages.add(system);

            JsonObject user = new JsonObject();
            user.addProperty("role", "user");
            user.addProperty(
                    "content",
                    "Minecraft player " + playerName
                            + " asks: " + prompt
            );
            messages.add(user);

            body.add("messages", messages);

            int timeout = Math.max(
                    5,
                    config.getInt(
                            "ai.request-timeout-seconds", 30
                    )
            );

            HttpRequest.Builder requestBuilder =
                    HttpRequest.newBuilder()
                            .uri(URI.create(
                                    baseUrl + "/chat/completions"
                            ))
                            .timeout(Duration.ofSeconds(timeout))
                            .header(
                                    "Content-Type",
                                    "application/json"
                            )
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            body.toString()
                                    )
                            );

            String apiKey = config.getString(
                    "ai.api-key", ""
            ).trim();

            if (!apiKey.isEmpty()) {
                requestBuilder.header(
                        "Authorization",
                        "Bearer " + apiKey
                );
            }

            HttpResponse<String> response = httpClient.send(
                    requestBuilder.build(),
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() < 200
                    || response.statusCode() >= 300) {

                getLogger().warning(
                        "AI endpoint returned HTTP "
                                + response.statusCode()
                );

                sendError(playerId);
                return;
            }

            JsonObject json = JsonParser.parseString(
                    response.body()
            ).getAsJsonObject();

            String answer = json
                    .getAsJsonArray("choices")
                    .get(0).getAsJsonObject()
                    .getAsJsonObject("message")
                    .get("content").getAsString().trim();

            if (answer.isBlank()) {
                answer = "I have no answer right now.";
            }

            String finalAnswer = answer;

            Bukkit.getScheduler().runTask(this, () -> {

                Player player = Bukkit.getPlayer(playerId);

                if (player != null && player.isOnline()) {

                    String prefix = getConfig().getString(
                            "messages.prefix",
                            "&8[&bAI&8] &r"
                    );

                    player.sendMessage(
                            LEGACY.deserialize(
                                    prefix + "&f" + finalAnswer
                            )
                    );
                }
            });

        } catch (Exception exception) {

            getLogger().warning(
                    "AI request failed: "
                            + exception.getClass().getSimpleName()
                            + ": " + exception.getMessage()
            );

            sendError(playerId);
        }
    }

    // ==========================================
    // ERROR HANDLING
    // ==========================================

    private void sendError(UUID playerId) {

        Bukkit.getScheduler().runTask(this, () -> {

            Player player = Bukkit.getPlayer(playerId);

            if (player != null && player.isOnline()) {
                sendConfigured(
                        player,
                        "messages.error",
                        "&cThe AI is currently unavailable. Please try again later."
                );
            }
        });
    }

    // ==========================================
    // CONFIGURED MESSAGES
    // ==========================================

    private void sendConfigured(
            CommandSender sender,
            String path,
            String fallback) {

        sender.sendMessage(
                LEGACY.deserialize(
                        getConfig().getString(path, fallback)
                )
        );
    }

    private void sendConfigured(
            CommandSender sender,
            String path,
            String fallback,
            String placeholder,
            String value) {

        sender.sendMessage(
                LEGACY.deserialize(
                        getConfig()
                                .getString(path, fallback)
                                .replace(placeholder, value)
                )
        );
    }
}
