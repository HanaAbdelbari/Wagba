package com.wagba.simulator.merchant;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class MerchantBootstrap implements ApplicationRunner {

    private final MerchantProvisioner provisioner;

    @Override
    public void run(ApplicationArguments args) {
        Merchant merchant = provisioner.ensureConfiguredMerchant();
        log.info("Merchant ready: {} ({})", merchant.getName(), merchant.getId());
    }
}