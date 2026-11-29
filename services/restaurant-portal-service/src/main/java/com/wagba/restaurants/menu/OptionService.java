package com.wagba.restaurants.menu;

import com.wagba.restaurants.audit.AuditService;
import com.wagba.restaurants.common.Changes;
import com.wagba.restaurants.common.DuplicateNameException;
import com.wagba.restaurants.common.InvalidRequestException;
import com.wagba.restaurants.common.MenuNotFoundException;
import com.wagba.restaurants.common.RestaurantStateException;
import com.wagba.restaurants.menu.dto.*;
import com.wagba.restaurants.outbox.OutboxService;
import com.wagba.restaurants.restaurant.Restaurant;
import com.wagba.restaurants.restaurant.RestaurantRepository;
import com.wagba.restaurants.restaurant.RestaurantStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static com.wagba.restaurants.menu.MenuEventPayloads.optionsSnapshot;
import static com.wagba.restaurants.menu.MenuEventPayloads.version;

@Service
@RequiredArgsConstructor
public class OptionService {

    private static final int MAX_GROUPS_PER_ITEM = 10;
    private static final int MAX_OPTIONS_PER_GROUP = 30;

    private static final String ITEM = "MenuItem";
    private static final String GROUP = "OptionGroup";
    private static final String OPTION = "Option";

    private final RestaurantRepository restaurantRepository;
    private final MenuItemRepository itemRepository;
    private final OptionGroupRepository groupRepository;
    private final MenuOptionRepository optionRepository;
    private final AuditService auditService;
    private final OutboxService outboxService;

    private record OwnedItem(MenuItem item, Restaurant restaurant) {
    }

    private record OwnedGroup(OptionGroup group, MenuItem item, Restaurant restaurant) {
    }

    private record OwnedOption(MenuOption option, OptionGroup group, MenuItem item, Restaurant restaurant) {
    }

    // ============================================================== groups

    @Transactional
    public OptionGroupResponse createGroup(UUID ownerId, UUID itemId, CreateOptionGroupRequest request) {
        OwnedItem owned = findOwnedActiveItem(ownerId, itemId);
        requireEditable(owned.restaurant());
        MenuItem item = owned.item();

        int min = request.minSelections() == null ? 0 : request.minSelections();
        int max = request.maxSelections() == null ? 1 : request.maxSelections();
        validateSelections(min, max);

        List<CreateOptionGroupRequest.OptionInput> inputs = request.options() == null ? List.of() : request.options();
        requireDistinctNames(inputs);

        String name = request.name().trim();
        if (groupRepository.countByItemIdAndActiveTrue(itemId) >= MAX_GROUPS_PER_ITEM) {
            throw new RestaurantStateException("An item can have at most " + MAX_GROUPS_PER_ITEM + " option groups");
        }
        if (groupRepository.existsByItemIdAndNameIgnoreCaseAndActiveTrue(itemId, name)) {
            throw new DuplicateNameException("An option group named '" + name + "' already exists for this item");
        }

        OptionGroup group = new OptionGroup();
        group.setItemId(itemId);
        group.setName(name);
        group.setMinSelections(min);
        group.setMaxSelections(max);
        group.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        saveOrConflict(() -> groupRepository.saveAndFlush(group), "option group", name);

        List<MenuOption> options = new ArrayList<>();
        for (CreateOptionGroupRequest.OptionInput input : inputs) {
            MenuOption o = new MenuOption();
            o.setGroupId(group.getId());
            o.setName(input.name().trim());
            o.setExtraPriceMinor(input.extraPriceMinor() == null ? 0 : input.extraPriceMinor());
            o.setSortOrder(input.sortOrder() == null ? options.size() : input.sortOrder());
            options.add(o);
        }
        List<MenuOption> savedOptions = options.isEmpty() ? List.of()
                : saveOrConflict(() -> optionRepository.saveAllAndFlush(options), "option", name);

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("name", name);
        changes.put("minSelections", String.valueOf(min));
        changes.put("maxSelections", String.valueOf(max));
        changes.put("options", String.valueOf(savedOptions.size()));
        auditService.record(ownerId, owned.restaurant().getId(), GROUP, group.getId(),
                "OPTION_GROUP_CREATED", changes, null);
        publishOptionsChanged(item, owned.restaurant());

        return OptionGroupResponse.from(group, savedOptions);
    }

    @Transactional
    public OptionGroupResponse updateGroup(UUID ownerId, UUID groupId, UpdateOptionGroupRequest request) {
        OwnedGroup owned = findOwnedGroup(ownerId, groupId);
        requireEditable(owned.restaurant());
        requireUsable(owned);
        OptionGroup g = owned.group();

        String name = request.name() != null ? request.name().trim() : g.getName();
        int min = request.minSelections() != null ? request.minSelections() : g.getMinSelections();
        int max = request.maxSelections() != null ? request.maxSelections() : g.getMaxSelections();
        validateSelections(min, max);

        if (!name.equals(g.getName())
                && groupRepository.existsByItemIdAndNameIgnoreCaseAndActiveTrueAndIdNot(g.getItemId(), name, g.getId())) {
            throw new DuplicateNameException("An option group named '" + name + "' already exists for this item");
        }

        Map<String, Object> changes = new LinkedHashMap<>();
        Changes.track(changes, "name", g.getName(), name);
        Changes.track(changes, "minSelections", g.getMinSelections(), min);
        Changes.track(changes, "maxSelections", g.getMaxSelections(), max);
        if (request.sortOrder() != null) {
            Changes.track(changes, "sortOrder", g.getSortOrder(), request.sortOrder());
            g.setSortOrder(request.sortOrder());
        }
        if (changes.isEmpty()) {
            return groupResponse(g); // nothing changed: no write, no audit, no event
        }
        g.setName(name);
        g.setMinSelections(min);
        g.setMaxSelections(max);
        saveOrConflict(() -> groupRepository.saveAndFlush(g), "option group", name);

        auditService.record(ownerId, owned.restaurant().getId(), GROUP, g.getId(),
                "OPTION_GROUP_UPDATED", changes, null);
        publishOptionsChanged(owned.item(), owned.restaurant());

        return groupResponse(g);
    }

    @Transactional
    public void archiveGroup(UUID ownerId, UUID groupId) {
        OwnedGroup owned = findOwnedGroup(ownerId, groupId);
        requireEditable(owned.restaurant());
        OptionGroup g = owned.group();

        if (!g.isActive()) {
            return; // already archived
        }
        g.setActive(false);
        groupRepository.saveAndFlush(g);

        auditService.record(ownerId, owned.restaurant().getId(), GROUP, g.getId(),
                "OPTION_GROUP_ARCHIVED", Map.of("name", g.getName()), null);
        publishOptionsChanged(owned.item(), owned.restaurant());
    }

    // ============================================================= options

    @Transactional
    public OptionResponse createOption(UUID ownerId, UUID groupId, CreateOptionRequest request) {
        OwnedGroup owned = findOwnedGroup(ownerId, groupId);
        requireEditable(owned.restaurant());
        requireUsable(owned);

        String name = request.name().trim();
        if (optionRepository.countByGroupIdAndActiveTrue(groupId) >= MAX_OPTIONS_PER_GROUP) {
            throw new RestaurantStateException("A group can have at most " + MAX_OPTIONS_PER_GROUP + " options");
        }
        if (optionRepository.existsByGroupIdAndNameIgnoreCaseAndActiveTrue(groupId, name)) {
            throw new DuplicateNameException("An option named '" + name + "' already exists in this group");
        }

        MenuOption o = new MenuOption();
        o.setGroupId(groupId);
        o.setName(name);
        o.setExtraPriceMinor(request.extraPriceMinor() == null ? 0 : request.extraPriceMinor());
        o.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        saveOrConflict(() -> optionRepository.saveAndFlush(o), "option", name);

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("name", name);
        changes.put("extraPriceMinor", String.valueOf(o.getExtraPriceMinor()));
        changes.put("groupId", groupId.toString());
        auditService.record(ownerId, owned.restaurant().getId(), OPTION, o.getId(), "OPTION_CREATED", changes, null);
        publishOptionsChanged(owned.item(), owned.restaurant());

        return OptionResponse.from(o);
    }

    @Transactional
    public OptionResponse updateOption(UUID ownerId, UUID optionId, UpdateOptionRequest request) {
        OwnedOption owned = findOwnedOption(ownerId, optionId);
        requireEditable(owned.restaurant());
        MenuOption o = owned.option();
        if (!o.isActive() || !owned.group().isActive() || !owned.item().isActive()) {
            throw new MenuNotFoundException("Option not found");
        }

        Map<String, Object> changes = new LinkedHashMap<>();

        if (request.name() != null) {
            String name = request.name().trim();
            if (!name.equals(o.getName())
                    && optionRepository.existsByGroupIdAndNameIgnoreCaseAndActiveTrueAndIdNot(
                    o.getGroupId(), name, o.getId())) {
                throw new DuplicateNameException("An option named '" + name + "' already exists in this group");
            }
            Changes.track(changes, "name", o.getName(), name);
            o.setName(name);
        }
        if (request.extraPriceMinor() != null) {
            Changes.track(changes, "extraPriceMinor", o.getExtraPriceMinor(), request.extraPriceMinor());
            o.setExtraPriceMinor(request.extraPriceMinor());
        }
        if (request.sortOrder() != null) {
            Changes.track(changes, "sortOrder", o.getSortOrder(), request.sortOrder());
            o.setSortOrder(request.sortOrder());
        }
        if (changes.isEmpty()) {
            return OptionResponse.from(o);
        }

        saveOrConflict(() -> optionRepository.saveAndFlush(o), "option", o.getName());
        auditService.record(ownerId, owned.restaurant().getId(), OPTION, o.getId(), "OPTION_UPDATED", changes, null);
        publishOptionsChanged(owned.item(), owned.restaurant());

        return OptionResponse.from(o);
    }

    @Transactional
    public void archiveOption(UUID ownerId, UUID optionId) {
        OwnedOption owned = findOwnedOption(ownerId, optionId);
        requireEditable(owned.restaurant());
        MenuOption o = owned.option();

        if (!o.isActive()) {
            return; // already archived
        }
        o.setActive(false);
        optionRepository.saveAndFlush(o);

        auditService.record(ownerId, owned.restaurant().getId(), OPTION, o.getId(),
                "OPTION_ARCHIVED", Map.of("name", o.getName()), null);
        publishOptionsChanged(owned.item(), owned.restaurant());
    }

    // ============================================================ helpers

    /**
     * The item owns its options. Touching it bumps its version, so every options change has a
     * new aggregate version, and two parallel changes to the same item cannot both win.
     */
    private void publishOptionsChanged(MenuItem item, Restaurant restaurant) {
        item.setUpdatedAt(Instant.now());
        itemRepository.saveAndFlush(item);

        List<OptionGroup> groups = groupRepository
                .findByItemIdInAndActiveTrueOrderBySortOrderAscNameAsc(List.of(item.getId()));
        List<UUID> groupIds = groups.stream().map(OptionGroup::getId).toList();
        List<MenuOption> options = groupIds.isEmpty() ? List.of()
                : optionRepository.findByGroupIdInAndActiveTrueOrderBySortOrderAscNameAsc(groupIds);

        outboxService.publish(ITEM, item.getId(), version(item), "ItemOptionsChanged",
                optionsSnapshot(item, restaurant.getCurrency(), groups, options));
    }

    private OptionGroupResponse groupResponse(OptionGroup g) {
        List<MenuOption> options = optionRepository
                .findByGroupIdInAndActiveTrueOrderBySortOrderAscNameAsc(List.of(g.getId()));
        return OptionGroupResponse.from(g, options);
    }

    /** Somebody else's item looks exactly like a missing one. */
    private OwnedItem findOwnedActiveItem(UUID ownerId, UUID itemId) {
        MenuItem item = itemRepository.findById(itemId)
                .filter(MenuItem::isActive)
                .orElseThrow(() -> new MenuNotFoundException("Item not found"));
        Restaurant r = restaurantRepository.findById(item.getRestaurantId())
                .filter(x -> x.getOwnerUserId().equals(ownerId))
                .orElseThrow(() -> new MenuNotFoundException("Item not found"));
        return new OwnedItem(item, r);
    }

    private OwnedGroup findOwnedGroup(UUID ownerId, UUID groupId) {
        OptionGroup g = groupRepository.findById(groupId)
                .orElseThrow(() -> new MenuNotFoundException("Option group not found"));
        MenuItem item = itemRepository.findById(g.getItemId())
                .orElseThrow(() -> new MenuNotFoundException("Option group not found"));
        Restaurant r = restaurantRepository.findById(item.getRestaurantId())
                .filter(x -> x.getOwnerUserId().equals(ownerId))
                .orElseThrow(() -> new MenuNotFoundException("Option group not found"));
        return new OwnedGroup(g, item, r);
    }

    private OwnedOption findOwnedOption(UUID ownerId, UUID optionId) {
        MenuOption o = optionRepository.findById(optionId)
                .orElseThrow(() -> new MenuNotFoundException("Option not found"));
        OptionGroup g = groupRepository.findById(o.getGroupId())
                .orElseThrow(() -> new MenuNotFoundException("Option not found"));
        MenuItem item = itemRepository.findById(g.getItemId())
                .orElseThrow(() -> new MenuNotFoundException("Option not found"));
        Restaurant r = restaurantRepository.findById(item.getRestaurantId())
                .filter(x -> x.getOwnerUserId().equals(ownerId))
                .orElseThrow(() -> new MenuNotFoundException("Option not found"));
        return new OwnedOption(o, g, item, r);
    }

    /** A group of an archived item, or an archived group, cannot be changed. */
    private static void requireUsable(OwnedGroup owned) {
        if (!owned.group().isActive() || !owned.item().isActive()) {
            throw new MenuNotFoundException("Option group not found");
        }
    }

    private static void requireEditable(Restaurant r) {
        if (r.getStatus() == RestaurantStatus.Suspended) {
            throw new RestaurantStateException("A suspended restaurant cannot be edited. Please contact support.");
        }
    }

    private static void validateSelections(int min, int max) {
        if (min < 0 || max < 1 || max < min) {
            throw new InvalidRequestException(
                    "minSelections must be 0 or more, maxSelections at least 1, and maxSelections not below minSelections");
        }
    }

    private static void requireDistinctNames(List<CreateOptionGroupRequest.OptionInput> inputs) {
        Set<String> seen = new HashSet<>();
        for (CreateOptionGroupRequest.OptionInput input : inputs) {
            if (!seen.add(input.name().trim().toLowerCase())) {
                throw new InvalidRequestException("Option names must be unique within a group: '"
                        + input.name().trim() + "' appears twice");
            }
        }
    }

    /** The unique indexes are the real guard: two parallel requests can both pass the pre-check. */
    private static <T> T saveOrConflict(Supplier<T> save, String what, String name) {
        try {
            return save.get();
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateNameException("The " + what + " name '" + name + "' is already in use");
        }
    }
}