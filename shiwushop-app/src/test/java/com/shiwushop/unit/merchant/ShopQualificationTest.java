package com.shiwushop.unit.merchant;

import com.shiwushop.merchant.entity.shop.Shop;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class ShopQualificationTest {
    @Test
    void expiredOrWithdrawnQualificationBlocksTradingButLegacyShopKeepsItsStatus() {
        LocalDate today = LocalDate.of(2030, 7, 8);
        Shop shop = new Shop();
        shop.setEnabled(1);
        assertTrue(shop.isTradingEnabled(today));

        shop.setQualificationValidUntil(today);
        assertTrue(shop.isTradingEnabled(today));
        shop.setQualificationValidUntil(today.minusDays(1));
        assertFalse(shop.isTradingEnabled(today));

        shop.setQualificationValidUntil(today.plusDays(1));
        shop.setQualificationRevoked(1);
        assertFalse(shop.isTradingEnabled(today));
    }
}
