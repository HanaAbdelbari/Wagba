package com.wagba.restaurants.quote;

import com.wagba.restaurants.common.InvalidRequestException;
import com.wagba.restaurants.common.RestaurantNotFoundException;
import com.wagba.restaurants.menu.Category;
import com.wagba.restaurants.menu.CategoryRepository;
import com.wagba.restaurants.menu.MenuItem;
import com.wagba.restaurants.menu.MenuItemRepository;
import com.wagba.restaurants.menu.MenuOption;
import com.wagba.restaurants.menu.MenuOptionRepository;
import com.wagba.restaurants.menu.OptionGroup;
import com.wagba.restaurants.menu.OptionGroupRepository;
import com.wagba.restaurants.restaurant.OpeningHours;
import com.wagba.restaurants.restaurant.Restaurant;
import com.wagba.restaurants.restaurant.RestaurantRepository;
import com.wagba.restaurants.restaurant.WorkingHours;
import com.wagba.restaurants.restaurant.WorkingHoursRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class QuoteService {

    private final RestaurantRepository restaurantRepository;
    private final WorkingHoursRepository workingHoursRepository;
    private final CategoryRepository categoryRepository;
    private final MenuItemRepository itemRepository;
    private final OptionGroupRepository groupRepository;
    private final MenuOptionRepository optionRepository;
    private final Clock clock;

    /** Everything the lines need, loaded once: six queries however many lines there are. */
    private record Catalog(Map<UUID, MenuItem> items,
                           Set<UUID> activeCategoryIds,
                           Map<UUID, List<OptionGroup>> groupsByItem,
                           Map<UUID, OptionGroup> groupsById,
                           Map<UUID, List<MenuOption>> optionsByGroup,
                           Map<UUID, MenuOption> optionsById) {
    }

    @Transactional(readOnly = true)
    public QuoteResponse quote(QuoteRequest request) {
        List<QuoteRequest.Line> lines = request.items();
        requireNoRepeatedOptions(lines);

        Restaurant restaurant = restaurantRepository.findById(request.restaurantId())
                .orElseThrow(() -> new RestaurantNotFoundException(request.restaurantId()));

        // restaurant-level reasons come first: there is no point checking the items of a closed restaurant
        List<QuoteProblem> problems = new ArrayList<>(restaurantProblems(restaurant));
        if (!problems.isEmpty()) {
            throw new QuoteRejectedException(problems);
        }

        Catalog catalog = loadCatalog(restaurant.getId(), lines);

        List<QuoteResponse.QuoteLine> quoted = new ArrayList<>();
        long subtotal = 0;
        for (int i = 0; i < lines.size(); i++) {
            QuoteResponse.QuoteLine line = priceLine(i, lines.get(i), catalog, problems);
            if (line != null) {
                quoted.add(line);
                subtotal = Math.addExact(subtotal, line.lineTotalMinor());
            }
        }

        // every problem of every line is reported together, so the customer can fix them in one go
        if (!problems.isEmpty()) {
            throw new QuoteRejectedException(problems);
        }
        return new QuoteResponse(restaurant.getId(), restaurant.getName(), restaurant.getCurrency(),
                quoted, subtotal, clock.instant());
    }

    // ------------------------------------------------------------ restaurant

    private List<QuoteProblem> restaurantProblems(Restaurant r) {
        if (!r.isPubliclyVisible()) { // not approved, or its owner is suspended
            return List.of(QuoteProblem.forRestaurant(QuoteProblem.RESTAURANT_UNAVAILABLE,
                    "The restaurant is not available"));
        }
        List<QuoteProblem> list = new ArrayList<>();
        if (!r.isAcceptingOrders()) {
            list.add(QuoteProblem.forRestaurant(QuoteProblem.RESTAURANT_NOT_ACCEPTING_ORDERS,
                    "The restaurant is not accepting orders right now"));
        }
        List<WorkingHours> hours = workingHoursRepository.findByRestaurantIdOrderByDayOfWeekAscOpensAtAsc(r.getId());
        if (!OpeningHours.isOpenAt(hours, ZoneId.of(r.getTimezone()), clock.instant())) {
            list.add(QuoteProblem.forRestaurant(QuoteProblem.RESTAURANT_CLOSED, "The restaurant is closed right now"));
        }
        return list;
    }

    // -------------------------------------------------------------- the lines

    private QuoteResponse.QuoteLine priceLine(int index, QuoteRequest.Line line, Catalog catalog,
                                              List<QuoteProblem> problems) {
        MenuItem item = catalog.items().get(line.itemId());
        if (item == null || !item.isActive() || !catalog.activeCategoryIds().contains(item.getCategoryId())) {
            problems.add(QuoteProblem.forItem(QuoteProblem.ITEM_NOT_FOUND, "Item not found",
                    index, line.itemId()));
            return null;
        }

        int problemsBefore = problems.size();

        if (!item.isAvailable()) {
            problems.add(QuoteProblem.forItem(QuoteProblem.ITEM_UNAVAILABLE,
                    "'" + item.getName() + "' is currently unavailable", index, item.getId()));
        }

        List<OptionGroup> groups = catalog.groupsByItem().getOrDefault(item.getId(), List.of());
        Set<UUID> groupIds = groups.stream().map(OptionGroup::getId).collect(Collectors.toSet());

        // an option counts only if it is active, in an active group, of THIS item
        List<MenuOption> chosen = new ArrayList<>();
        List<UUID> optionIds = line.optionIds() == null ? List.of() : line.optionIds();
        for (UUID optionId : optionIds) {
            MenuOption option = catalog.optionsById().get(optionId);
            if (option == null || !groupIds.contains(option.getGroupId())) {
                problems.add(QuoteProblem.forOption(QuoteProblem.OPTION_NOT_FOUND,
                        "Option not found for '" + item.getName() + "'", index, item.getId(), optionId));
            } else {
                chosen.add(option);
            }
        }

        Map<UUID, Long> chosenPerGroup = chosen.stream()
                .collect(Collectors.groupingBy(MenuOption::getGroupId, Collectors.counting()));

        for (OptionGroup group : groups) {
            int activeOptions = catalog.optionsByGroup().getOrDefault(group.getId(), List.of()).size();
            long count = chosenPerGroup.getOrDefault(group.getId(), 0L);

            if (group.getMinSelections() > activeOptions) {
                problems.add(QuoteProblem.forGroup(QuoteProblem.OPTION_GROUP_UNSATISFIABLE,
                        "'" + item.getName() + "' cannot be ordered right now: '" + group.getName()
                                + "' needs " + group.getMinSelections() + " option(s) but offers only " + activeOptions,
                        index, item.getId(), group.getId()));
            } else if (count < group.getMinSelections()) {
                problems.add(QuoteProblem.forGroup(QuoteProblem.OPTION_SELECTION_TOO_FEW,
                        "Choose at least " + group.getMinSelections() + " option(s) for '" + group.getName() + "'",
                        index, item.getId(), group.getId()));
            } else if (count > group.getMaxSelections()) {
                problems.add(QuoteProblem.forGroup(QuoteProblem.OPTION_SELECTION_TOO_MANY,
                        "Choose at most " + group.getMaxSelections() + " option(s) for '" + group.getName() + "'",
                        index, item.getId(), group.getId()));
            }
        }

        if (problems.size() > problemsBefore) {
            return null; // this line has problems: do not price it
        }

        // options in menu order: by group, then by their own order
        Comparator<MenuOption> menuOrder = Comparator
                .comparingInt((MenuOption o) -> catalog.groupsById().get(o.getGroupId()).getSortOrder())
                .thenComparingInt(MenuOption::getSortOrder)
                .thenComparing(MenuOption::getName);
        chosen.sort(menuOrder);

        long optionsUnitTotal = 0;
        List<QuoteResponse.QuoteOption> optionDtos = new ArrayList<>();
        for (MenuOption o : chosen) {
            optionsUnitTotal = Math.addExact(optionsUnitTotal, o.getExtraPriceMinor());
            optionDtos.add(new QuoteResponse.QuoteOption(o.getId(), o.getGroupId(),
                    catalog.groupsById().get(o.getGroupId()).getName(), o.getName(), o.getExtraPriceMinor()));
        }

        long unitPrice = Math.addExact(item.getPriceMinor(), optionsUnitTotal);
        long lineTotal = Math.multiplyExact(unitPrice, (long) line.quantity());

        return new QuoteResponse.QuoteLine(item.getId(), item.getName(), line.quantity(), item.getPriceMinor(),
                optionDtos, optionsUnitTotal, unitPrice, lineTotal, item.getVersion());
    }

    // ---------------------------------------------------------------- loading

    private Catalog loadCatalog(UUID restaurantId, List<QuoteRequest.Line> lines) {
        Set<UUID> itemIds = lines.stream().map(QuoteRequest.Line::itemId).collect(Collectors.toSet());

        // only items of THIS restaurant: an item of another restaurant is simply "not found"
        Map<UUID, MenuItem> items = itemRepository.findByIdInAndRestaurantId(itemIds, restaurantId).stream()
                .collect(Collectors.toMap(MenuItem::getId, Function.identity()));

        Set<UUID> categoryIds = items.values().stream().map(MenuItem::getCategoryId).collect(Collectors.toSet());
        Set<UUID> activeCategoryIds = categoryIds.isEmpty() ? Set.of()
                : categoryRepository.findAllById(categoryIds).stream()
                .filter(Category::isActive).map(Category::getId).collect(Collectors.toSet());

        List<UUID> activeItemIds = items.values().stream().filter(MenuItem::isActive).map(MenuItem::getId).toList();
        List<OptionGroup> groups = activeItemIds.isEmpty() ? List.of()
                : groupRepository.findByItemIdInAndActiveTrueOrderBySortOrderAscNameAsc(activeItemIds);

        List<UUID> groupIds = groups.stream().map(OptionGroup::getId).toList();
        List<MenuOption> options = groupIds.isEmpty() ? List.of()
                : optionRepository.findByGroupIdInAndActiveTrueOrderBySortOrderAscNameAsc(groupIds);

        return new Catalog(
                items,
                activeCategoryIds,
                groups.stream().collect(Collectors.groupingBy(OptionGroup::getItemId)),
                groups.stream().collect(Collectors.toMap(OptionGroup::getId, Function.identity())),
                options.stream().collect(Collectors.groupingBy(MenuOption::getGroupId)),
                options.stream().collect(Collectors.toMap(MenuOption::getId, Function.identity())));
    }

    private static void requireNoRepeatedOptions(List<QuoteRequest.Line> lines) {
        for (int i = 0; i < lines.size(); i++) {
            List<UUID> ids = lines.get(i).optionIds();
            if (ids != null && new HashSet<>(ids).size() != ids.size()) {
                throw new InvalidRequestException("Line " + (i + 1) + " selects the same option more than once");
            }
        }
    }
}