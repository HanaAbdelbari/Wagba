package com.wagba.restaurants.menu.dto;

import com.wagba.restaurants.menu.MenuOption;
import com.wagba.restaurants.menu.OptionGroup;

import java.util.List;
import java.util.UUID;

/**
 * The owner's view of a group. satisfiable is false when the group is required but has fewer
 * active options than minSelections: the item cannot be ordered until options are added.
 */
public record OptionGroupResponse(
        UUID id,
        UUID itemId,
        String name,
        int minSelections,
        int maxSelections,
        boolean required,
        //بتقول فقط إن المجموعة دي عندها اختيارات نشطة كفاية لتلبية الحد الأدنى
        boolean satisfiable,
        int sortOrder,
        boolean active,
        List<OptionResponse> options
) {
    /** The options passed in must be the group's active options, already ordered. */
    public static OptionGroupResponse from(OptionGroup g, List<MenuOption> activeOptions) {
        List<OptionResponse> list = activeOptions.stream().map(OptionResponse::from).toList();
        return new OptionGroupResponse(g.getId(), g.getItemId(), g.getName(), g.getMinSelections(),
                g.getMaxSelections(), g.getMinSelections() > 0, list.size() >= g.getMinSelections(),
                g.getSortOrder(), g.isActive(), list);
    }
}