package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.ability.AbilityCoordinator;
import me.ifyouneedme.relichunt.ability.AbilityService;
import me.ifyouneedme.relichunt.ability.CooldownManager;
import me.ifyouneedme.relichunt.command.AdminService;
import me.ifyouneedme.relichunt.command.RelicHuntCommand;
import me.ifyouneedme.relichunt.config.ConfigBundle;
import me.ifyouneedme.relichunt.config.ConfigLoader;
import me.ifyouneedme.relichunt.config.ConfigManager;
import me.ifyouneedme.relichunt.config.Settings;
import me.ifyouneedme.relichunt.discovery.ContainerService;
import me.ifyouneedme.relichunt.discovery.DiscoveryService;
import me.ifyouneedme.relichunt.gui.CollectionMenu;
import me.ifyouneedme.relichunt.gui.EditorMenu;
import me.ifyouneedme.relichunt.gui.MenuListener;
import me.ifyouneedme.relichunt.player.PlayerService;
import me.ifyouneedme.relichunt.relic.DeliveryService;
import me.ifyouneedme.relichunt.relic.InstanceRegistry;
import me.ifyouneedme.relichunt.relic.InventoryGuard;
import me.ifyouneedme.relichunt.relic.RelicItems;
import me.ifyouneedme.relichunt.relic.RestrictionListener;
import me.ifyouneedme.relichunt.storage.AsyncStorage;
import me.ifyouneedme.relichunt.storage.ContainerRecord;
import me.ifyouneedme.relichunt.storage.InstanceRecord;
import me.ifyouneedme.relichunt.storage.RelicStorage;
import me.ifyouneedme.relichunt.util.BukkitValidator;
import me.ifyouneedme.relichunt.util.Messages;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Needy RelicHunt, (c) ifyouneedme_. Wires the modules together. */
public final class RelicHuntPlugin extends JavaPlugin {
    private record Startup(List<InstanceRecord> instances, Map<String, Long> cooldowns,
                           List<ContainerRecord> containers) {
    }

    private final InstanceRegistry registry = new InstanceRegistry();
    private final CooldownManager cooldowns = new CooldownManager();
    private ConfigManager configs;
    private Messages messages;
    private AsyncStorage storage;
    private RelicItems items;
    private InventoryGuard guard;
    private DeliveryService delivery;
    private PlayerService players;
    private DiscoveryService discovery;
    private ContainerService containers;
    private AbilityService abilities;
    private MenuListener menus;
    private CollectionMenu collection;
    private EditorMenu editor;
    private AdminService admin;

    @Override
    public void onEnable() {
        configs = new ConfigManager(this, new BukkitValidator());
        Startup startup;
        try {
            ConfigLoader.Result result = configs.loadInitial();
            result.errors().forEach(error -> getLogger().severe("Skipped invalid entry: " + error));
            result.warnings().forEach(getLogger()::warning);
            storage = new AsyncStorage(createStorage(configs.bundle().settings().storage()), getLogger());
            // Startup is the one place where waiting for the database is acceptable.
            startup = storage.query(db -> {
                db.migrate();
                return new Startup(db.loadInstances(), db.loadCooldowns(System.currentTimeMillis()),
                        db.containers());
            }).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Needy RelicHunt could not start", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        messages = new Messages(configs);
        items = new RelicItems(this, this::bundle);
        guard = new InventoryGuard(this);
        delivery = new DeliveryService(this);
        players = new PlayerService(this);
        discovery = new DiscoveryService(this);
        containers = new ContainerService(this);
        abilities = new AbilityService(this, new AbilityCoordinator(cooldowns));
        menus = new MenuListener(this);
        collection = new CollectionMenu(this);
        editor = new EditorMenu(this);
        admin = new AdminService(this);

        registry.putAll(startup.instances());
        cooldowns.restore(startup.cooldowns());
        containers.load(startup.containers());

        for (Listener listener : new Listener[]{menus, new RestrictionListener(this), players, discovery,
                containers, abilities}) {
            getServer().getPluginManager().registerEvents(listener, this);
        }
        PluginCommand command = getCommand("relichunt");
        if (command != null) {
            RelicHuntCommand executor = new RelicHuntCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }
        getServer().getOnlinePlayers().forEach(players::load);
    }

    @Override
    public void onDisable() {
        if (menus != null) {
            menus.closeAll();
        }
        if (abilities != null) {
            for (Player player : getServer().getOnlinePlayers()) {
                abilities.end(player);
            }
        }
        if (storage != null) {
            storage.close();
        }
    }

    private RelicStorage createStorage(Settings.StorageSettings settings) {
        if (settings.mysql()) {
            return RelicStorage.mysql(settings.host(), settings.port(), settings.database(), settings.username(),
                    settings.password(), settings.useSsl(), settings.tablePrefix());
        }
        return RelicStorage.sqlite(new File(getDataFolder(), settings.sqliteFile()).getAbsolutePath(),
                settings.tablePrefix());
    }

    /** Runs one of the callbacks on the server thread once the future completes. */
    public <T> void whenDone(CompletableFuture<T> future, Consumer<T> success, Runnable failure) {
        future.whenComplete((value, error) -> {
            if (!isEnabled()) {
                return;
            }
            try {
                getServer().getScheduler().runTask(this, () -> {
                    if (error == null) {
                        success.accept(value);
                    } else {
                        failure.run();
                    }
                });
            } catch (IllegalPluginAccessException ignored) {
                // The plugin was disabled in the meantime; the database already holds the result.
            }
        });
    }

    public ConfigBundle bundle() {
        return configs.bundle();
    }

    public ConfigManager configs() {
        return configs;
    }

    public Messages messages() {
        return messages;
    }

    public AsyncStorage storage() {
        return storage;
    }

    public InstanceRegistry registry() {
        return registry;
    }

    public CooldownManager cooldowns() {
        return cooldowns;
    }

    public RelicItems items() {
        return items;
    }

    public InventoryGuard guard() {
        return guard;
    }

    public DeliveryService delivery() {
        return delivery;
    }

    public PlayerService players() {
        return players;
    }

    public DiscoveryService discovery() {
        return discovery;
    }

    public ContainerService containers() {
        return containers;
    }

    public AbilityService abilities() {
        return abilities;
    }

    public MenuListener menus() {
        return menus;
    }

    public CollectionMenu collection() {
        return collection;
    }

    public EditorMenu editor() {
        return editor;
    }

    public AdminService admin() {
        return admin;
    }
}
