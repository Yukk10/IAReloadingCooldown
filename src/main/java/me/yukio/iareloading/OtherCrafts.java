package me.yukio.iareloading;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Мост к меню ItemsAdder 5.0.0-beta-8. В публичном API нет регистрации категорий. */
final class OtherCrafts {
    private static final String ID = "iareloading_other_crafts";
    private Runnable cleanup;

    void remove() {
        if (cleanup != null) {
            cleanup.run();
            cleanup = null;
        }
    }

    void refresh(Plugin ia, Logger log, List<String> hiddenRecipes) {
        if (ia == null || !ia.isEnabled()) return;
        try {
            Set<String> hidden = new HashSet<>();
            for (String id : hiddenRecipes) hidden.add(id.strip().toLowerCase(Locale.ROOT));
            install(ia.getClass().getClassLoader(), hidden);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            log.log(Level.WARNING, "Не удалось добавить «Другие крафты» в /ia. "
                    + "Проверьте совместимость с ItemsAdder 5.0.0-beta-8.", ex);
        }
    }

    @SuppressWarnings("unchecked")
    private void install(ClassLoader loader, Set<String> hidden) throws ReflectiveOperationException {
        var api = loader.loadClass("dev.lone.itemsadder.api.ItemsAdder");
        if (!Boolean.TRUE.equals(api.getMethod("areItemsLoaded").invoke(null))) return;

        var coreType = loader.loadClass("itemsadder.m.d");
        var categoryType = loader.loadClass("itemsadder.m.aja");
        var entryType = loader.loadClass("itemsadder.m.ajd");
        var stackType = loader.loadClass("itemsadder.m.xo");
        var recipeType = loader.loadClass("itemsadder.m.aeh");
        var cookingType = loader.loadClass("itemsadder.m.aep");
        var machine = cookingType.getMethod("Kj");
        // В beta-8 JV() принимает рецепты верстака (aeu) и готовки (aep).
        var craftingOrCooking = recipeType.getMethod("JV");
        Object core = coreType.getMethod("r").invoke(null);
        Object gui = coreType.getField("bB").get(core);
        Object menu = gui.getClass().getField("aJX").get(gui);
        var menuType = menu.getClass();
        var ordered = (List<Object>) menuType.getMethod("LO").invoke(menu);
        var index = menuType.getDeclaredField("aIO");
        index.setAccessible(true);
        var byId = (Map<String, Object>) index.get(menu);
        var catalog = (Map<?, ?>) menuType.getField("aIQ").get(menu);
        remove();
        if (byId.containsKey(ID)) return;

        // Используем фактическое содержимое категорий после обработки масок и hide_items.
        var entries = categoryType.getMethod("Ma");
        var covered = new HashSet<Object>();
        for (Object category : ordered) covered.addAll((List<?>) entries.invoke(category));

        Component title = Component.text("Другие крафты").decoration(TextDecoration.ITALIC, false);
        Object category = categoryType.getConstructor(String.class, String.class, String.class,
                menuType, ItemStack.class, Component.class, Component.class, String.class, String.class)
                .newInstance(ID, null, null, menu, new ItemStack(Material.CRAFTING_TABLE),
                        title, title, "CRAFTING_TABLE", null);
        categoryType.getMethod("cc", int.class).invoke(category, -1);
        // IA оборачивает название в свой компонент. Отключаем курсив и на корневом уровне.
        ItemStack categoryIcon = (ItemStack) categoryType.getMethod("LZ").invoke(category);
        categoryIcon.editMeta(meta -> meta.displayName(title));
        var add = categoryType.getMethod("a", String.class, entryType);
        var stack = stackType.getConstructor(loader.loadClass("itemsadder.m.cao"),
                String.class, String.class, Material.class);
        var entry = entryType.getConstructor(gui.getClass(), menuType, stackType, boolean.class);
        var pages = entryType.getField("aJB");
        var customResult = recipeType.getMethod("JS");
        var result = recipeType.getMethod("getResultItemStackCopy");
        var hasIngredients = recipeType.getMethod("JU");
        var namespacedId = stackType.getMethod("getNamespacedID");
        var recipeKey = recipeType.getMethod("getNamespacedKey");
        var sourcePath = recipeType.getField("aBm");
        var excluded = new HashSet<Object>();
        var recipes = new ArrayList<>();
        for (Object recipe : (List<?>) api.getMethod("getAllRecipes").invoke(null)) {
            if (!(boolean) craftingOrCooking.invoke(recipe) || !(boolean) hasIngredients.invoke(recipe)) continue;
            recipes.add(recipe);
            if (hidden.isEmpty()) continue;
            var key = (NamespacedKey) recipeKey.invoke(recipe);
            if (key == null) continue;
            String id = key.getKey();
            // aBm хранит путь секции YAML до добавления номера pattern или типа печи.
            // Не отрезаем _0 у самого ID: это может быть частью имени рецепта.
            String path = (String) sourcePath.get(recipe);
            if (path != null && (path.startsWith("recipes.crafting_table.") || path.startsWith("recipes.cooking."))) {
                id = path.substring(path.indexOf('.', "recipes.".length()) + 1).toLowerCase(Locale.ROOT);
            } else if (cookingType.isInstance(recipe)) {
                // IA регистрирует leather_cooked как furnace_leather_cooked и т.д.
                String prefix = ((Material) machine.invoke(recipe)).name().toLowerCase(Locale.ROOT) + "_";
                if (id.startsWith(prefix)) id = id.substring(prefix.length());
            }
            if (hidden.contains(id) || hidden.contains(key.getNamespace() + ":" + id)) {
                excluded.add(recipe);
            }
        }
        var vanilla = new LinkedHashMap<Material, ArrayList<Object>>();
        for (Object recipe : recipes) {
            if (excluded.contains(recipe)) continue;
            Object custom = customResult.invoke(recipe);
            if (custom != null) {
                // Сохраняем ограничения видимости и клика, заданные автором предмета.
                String id = (String) namespacedId.invoke(custom);
                Object existing = catalog.get(id);
                if (existing == null || !covered.add(existing)) continue;
                if (!excluded.isEmpty() && pages.get(existing) instanceof List<?> original) {
                    // У каталога IA общие кнопки. Фильтруем только локальную копию для этой категории.
                    var visible = new ArrayList<>(original);
                    if (visible.removeAll(excluded)) {
                        if (visible.isEmpty()) continue;
                        var disabled = entryType.getDeclaredField("aJC");
                        disabled.setAccessible(true);
                        existing = entry.newInstance(gui, menu, custom, !disabled.getBoolean(existing));
                        pages.set(existing, visible);
                    }
                }
                add.invoke(category, id, existing);
                continue;
            }

            ItemStack output = (ItemStack) result.invoke(recipe);
            if (output == null || output.getType().isAir()) continue;
            Material material = output.getType();
            var variants = vanilla.get(material);
            if (variants == null) {
                // Только значок для GUI. В реестры предметов и рецептов ничего не записываем.
                String key = material.key().value();
                ItemStack icon = (ItemStack) stack.newInstance(null, "minecraft", key, material);
                icon.setItemMeta(output.getItemMeta());
                Object button = entry.newInstance(gui, menu, icon, true);
                variants = new ArrayList<>();
                vanilla.put(material, variants);
                pages.set(button, variants);
                add.invoke(category, "minecraft:" + key, button);
            }
            variants.add(recipe);
        }

        ordered.add(category);
        byId.put(ID, category);
        cleanup = () -> {
            ordered.remove(category);
            byId.remove(ID, category);
        };
    }
}
