package com.wagba.orders.order;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** One line of an order: a snapshot of the item, its price and quantity at purchase time. */
@Entity
@Table(name = "order_items")
@Getter
@Setter
@NoArgsConstructor
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    /** The order the lines were sent in. */
    @Column(name = "line_number", nullable = false)
    private int lineNumber;

    @Column(name = "catalog_item_id", nullable = false)
    private UUID catalogItemId;

    @Column(name = "catalog_item_version")
    private Integer catalogItemVersion;

    @Column(name = "item_name", nullable = false, length = 150)
    private String itemName;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "base_unit_price_minor", nullable = false)
    private long baseUnitPriceMinor;

    @Column(name = "options_unit_total_minor", nullable = false)
    private long optionsUnitTotalMinor;

    /** quantity x (base + options): the database checks this. */
    @Column(name = "line_total_minor", nullable = false)
    private long lineTotalMinor;
}