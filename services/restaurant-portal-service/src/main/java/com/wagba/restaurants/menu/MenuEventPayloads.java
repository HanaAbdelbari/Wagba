package com.wagba.restaurants.menu;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** Event payloads hold strings, booleans and numbers only. */
public final class MenuEventPayloads {

    private MenuEventPayloads() {
    }

    public static int version(MenuItem i) {
        return i.getVersion() == null ? 0 : i.getVersion();
    }

    /** Full snapshot, so consumers (orders, reporting) never need to call back. */
    public static Map<String, Object> snapshot(MenuItem i, String currency) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("itemId", i.getId().toString());
        p.put("restaurantId", i.getRestaurantId().toString());
        p.put("categoryId", i.getCategoryId().toString());
        p.put("name", i.getName());
        p.put("description", i.getDescription());
        p.put("priceMinor", i.getPriceMinor());
        p.put("currency", currency);
        p.put("imageUrl", i.getImageUrl());
        p.put("available", i.isAvailable());
        p.put("active", i.isActive());
        return p;
    }

    //هنا مش محتاجين نبعت كل بيانات المنتج؛ لأن الحدث محدد جدًا: السعر اتغير.
    public static Map<String, Object> priceChanged(MenuItem i, String currency, long oldPriceMinor) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("itemId", i.getId().toString());
        p.put("restaurantId", i.getRestaurantId().toString());
        p.put("currency", currency);
        p.put("oldPriceMinor", oldPriceMinor);
        p.put("newPriceMinor", i.getPriceMinor());
        return p;
    }

    //دي بتتبعت لما حالة توفر المنتج تتغير
    public static Map<String, Object> availability(MenuItem i) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("itemId", i.getId().toString());
        p.put("restaurantId", i.getRestaurantId().toString());
        p.put("available", i.isAvailable());
        return p;
    }

    /** Everything the item offers right now, so a consumer never needs to merge single changes. */
    public static Map<String, Object> optionsSnapshot(MenuItem item, String currency,
                                                      List<OptionGroup> groups, List<MenuOption> options) {
        Map<UUID, List<MenuOption>> byGroup = options.stream().collect(Collectors.groupingBy(MenuOption::getGroupId));

        List<Map<String, Object>> groupList = new ArrayList<>();
        for (OptionGroup g : groups) {
            List<Map<String, Object>> optionList = new ArrayList<>();
            for (MenuOption o : byGroup.getOrDefault(g.getId(), List.of())) {
                Map<String, Object> om = new LinkedHashMap<>();
                om.put("optionId", o.getId().toString());
                om.put("name", o.getName());
                om.put("extraPriceMinor", o.getExtraPriceMinor());
                optionList.add(om);
            }
            Map<String, Object> gm = new LinkedHashMap<>();
            gm.put("groupId", g.getId().toString());
            gm.put("name", g.getName());
            gm.put("minSelections", g.getMinSelections());
            gm.put("maxSelections", g.getMaxSelections());
            gm.put("required", g.getMinSelections() > 0);
            gm.put("options", optionList);
            groupList.add(gm);
        }

        Map<String, Object> p = new LinkedHashMap<>();
        p.put("itemId", item.getId().toString());
        p.put("restaurantId", item.getRestaurantId().toString());
        p.put("currency", currency);
        p.put("groups", groupList);
        return p;
    }
}