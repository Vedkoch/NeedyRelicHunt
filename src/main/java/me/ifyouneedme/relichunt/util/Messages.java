package me.ifyouneedme.relichunt.util;

import me.ifyouneedme.relichunt.config.ConfigManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;

public final class Messages {
    private final ConfigManager configs;

    public Messages(ConfigManager configs) {
        this.configs = configs;
    }

    public Component render(String key, TagResolver... resolvers) {
        String raw = configs.messages().getString(key, key);
        TagResolver all = TagResolver.builder()
                .resolver(Placeholder.parsed("prefix", configs.messages().getString("prefix", "")))
                .resolvers(resolvers)
                .build();
        return MiniMessage.miniMessage().deserialize(raw, all);
    }

    public void send(CommandSender to, String key, TagResolver... resolvers) {
        to.sendMessage(render(key, resolvers));
    }

    /** A placeholder whose value is shown literally. */
    public static TagResolver text(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    /** A placeholder holding administrator-authored MiniMessage. */
    public static TagResolver styled(String name, String miniMessage) {
        return Placeholder.component(name, Text.mm(miniMessage));
    }
}
