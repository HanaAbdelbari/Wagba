package com.wagba.simulator.merchant;

import com.wagba.simulator.common.Timestamped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Entity
@Table(name = "merchants")
@Getter
@Setter
@NoArgsConstructor
public class Merchant extends Timestamped {

    /** Assigned, not generated: the development merchant has a fixed id from the configuration. */
    @Id
    private UUID id;

    @Column(nullable = false, length = 150)
    private String name;

    /** SHA-256 of the API key as 64 lowercase hex characters. The key itself is never stored. */
    @Column(name = "api_key_hash", nullable = false, length = 64)
    private String apiKeyHash;

    @Column(name = "webhook_url", nullable = false)
    private String webhookUrl;

    /** AES-GCM, tied to this merchant's id. Read it through MerchantSecrets. */
    @Column(name = "webhook_secret_encrypted", nullable = false)
    private String webhookSecretEncrypted;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;
}