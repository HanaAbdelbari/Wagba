package com.wagba.orders.order;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** An option the customer chose for a line (a size, a topping), as it was at purchase time. */
@Entity
@Table(name = "order_item_options")
@Getter
@Setter
@NoArgsConstructor
public class OrderItemOption {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_item_id", nullable = false)
    private UUID orderItemId;

    /** Menu order within the line. */
    @Column(nullable = false)
    private int position;

    @Column(name = "catalog_group_id", nullable = false)
    private UUID catalogGroupId;

    @Column(name = "catalog_option_id", nullable = false)
    private UUID catalogOptionId;

    @Column(name = "group_name", nullable = false, length = 100)
    private String groupName;

    @Column(name = "option_name", nullable = false, length = 100)
    private String optionName;

    @Column(name = "extra_price_minor", nullable = false)
    private long extraPriceMinor;
}