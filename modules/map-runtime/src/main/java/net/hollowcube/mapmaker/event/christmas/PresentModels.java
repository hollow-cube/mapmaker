package net.hollowcube.mapmaker.event.christmas;

import net.hollowcube.mapmaker.to_be_refactored.BadSprite;

final class PresentModels {
    static final BadSprite RED_GOLD_GREEN = BadSprite.require("present_red_gold_green");

    private static final BadSprite[] BY_DAY = {
        BadSprite.require("present_white_red"),
        BadSprite.require("present_white_gold"),
        BadSprite.require("present_red_gold"),
        BadSprite.require("present_gold_green"),
        RED_GOLD_GREEN,
        BadSprite.require("present_red_green"),
        BadSprite.require("present_gold_red"),
    };

    static BadSprite forDay(int day) {
        if (day <= 0) return RED_GOLD_GREEN;
        return BY_DAY[(day - 1) % BY_DAY.length];
    }

    private PresentModels() {}
}
