package org.polyfrost.oneclient.bungee;

import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.event.PermissionCheckEvent;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.event.EventPriority;
import org.polyfrost.oneclient.api.OneClient;
import org.polyfrost.oneclient.common.OneClientServer;
import org.polyfrost.oneclient.common.protocol.Protocol;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

public final class OneClientBungeePlugin extends Plugin implements Listener {
    private OneClientServer server;
    private volatile String permission = "";

    @Override
    public void onEnable() {
        server = new OneClientServer(new BungeePlatform(this));
        reload();

        getProxy().registerChannel(Protocol.CHANNEL);
        getProxy().getPluginManager().registerListener(this, this);
        getProxy().getPluginManager().registerCommand(this, new OneClientCommand(this));

        OneClient.register(server);
    }

    @Override
    public void onDisable() {
        if (server == null) {
            return;
        }
        OneClient.unregister();
        getProxy().unregisterChannel(Protocol.CHANNEL);
        server = null;
    }

    /**
     * @return false if config.yml is invalid, which keeps the previous settings
     */
    boolean reload() {
        File file = new File(getDataFolder(), "config.yml");
        try {
            if (!file.exists()) {
                Files.createDirectories(getDataFolder().toPath());
                try (InputStream in = getResourceAsStream("config.yml")) {
                    Files.copy(in, file.toPath());
                }
            }
            Configuration config = ConfigurationProvider.getProvider(YamlConfiguration.class).load(file);
            server.setDefaultOptions(options(file));
            permission = config.getString("permission", "").trim();
            return true;
        } catch (YAMLException | IllegalArgumentException e) {
            getLogger().severe("Ignoring the changes in config.yml: " + e.getMessage());
            return false;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load " + file, e);
        }
    }

    // Bungee's Configuration splits every lookup on dots, so option keys like nametag.enabled are read from the raw YAML
    private static Map<String, Object> options(File file) throws IOException {
        Object root;
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            root = new Yaml().load(reader);
        }
        Map<String, Object> options = new LinkedHashMap<>();
        if (root instanceof Map) {
            Object node = ((Map<?, ?>) root).get("options");
            if (node != null && !(node instanceof Map)) {
                throw new IllegalArgumentException("options must be key: value pairs");
            }
            flatten("", node, options);
        }
        return options;
    }

    private static void flatten(String prefix, Object node, Map<String, Object> out) {
        if (!(node instanceof Map)) {
            return;
        }
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) node).entrySet()) {
            String key = prefix + entry.getKey();
            if (entry.getValue() instanceof Map) {
                flatten(key + ".", entry.getValue(), out);
            } else {
                out.put(key, entry.getValue());
            }
        }
    }

    OneClientServer server() {
        return server;
    }

    @EventHandler
    public void onPluginMessage(PluginMessageEvent event) {
        if (!Protocol.CHANNEL.equals(event.getTag())) {
            return;
        }
        event.setCancelled(true);
        if (event.getSender() instanceof ProxiedPlayer) {
            ProxiedPlayer player = (ProxiedPlayer) event.getSender();
            server.handlePluginMessage(player.getUniqueId(), player.getName(), event.getData());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPermissionCheck(PermissionCheckEvent event) {
        if (event.getSender() instanceof ProxiedPlayer
            && event.getPermission().equals(permission)
            && server.isOneClient(((ProxiedPlayer) event.getSender()).getUniqueId())) {
            event.setHasPermission(true);
        }
    }

    @EventHandler
    public void onDisconnect(PlayerDisconnectEvent event) {
        server.handleQuit(event.getPlayer().getUniqueId());
    }
}
