package com.provinggrounds.modes.br.ai;

import com.provinggrounds.special.SpecialType;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 檔案: AiGadgetEvaluator.java
 * 目的: 計畫書 L：把「AI 會用的新特殊道具」分成五類，AiSupport 依類別挑時機。
 *       RESKYDIVE 三種與 DOMAIN_EXPANSION 刻意不收：AI 不撿、不用。
 */
final class AiGadgetEvaluator {

    enum Tag {
        /** 保命脫身。 */
        RETREAT,
        /** 造掩體、佈陷阱。 */
        COVER,
        /** 擾亂近戰／交火中的敵人。 */
        DISRUPT,
        /** 欺敵：假箱、分身、假聲音、擬態。 */
        DECEPTION,
        /** 非戰鬥增益：跑圈、賭徒釣竿、穿牆趕路。 */
        BOOST
    }

    private static final Map<Tag, Set<SpecialType>> TAGS = new EnumMap<>(Tag.class);

    static {
        TAGS.put(Tag.RETREAT, EnumSet.of(SpecialType.UPDRAFT, SpecialType.SPRING_PAD, SpecialType.ETHEREAL,
            SpecialType.INVIS_CLOAK, SpecialType.RECALL, SpecialType.RECALL_PLUS));
        TAGS.put(Tag.COVER, EnumSet.of(SpecialType.QUICK_CEMENT, SpecialType.FLASH_TRIPWIRE,
            SpecialType.QUAKE_TRIPWIRE, SpecialType.ROOT_TRIPWIRE));
        TAGS.put(Tag.DISRUPT, EnumSet.of(SpecialType.GO_TO_SLEEP, SpecialType.BIG_HEAD, SpecialType.LOOK_UP_ONE,
            SpecialType.LOOK_UP_ALL, SpecialType.COCKROACH, SpecialType.FRIEND_OR_FOE, SpecialType.PARANOIA,
            SpecialType.RED_LIGHT, SpecialType.HUD_JAMMER));
        TAGS.put(Tag.DECEPTION, EnumSet.of(SpecialType.FAKE_CRATE_LOW, SpecialType.FAKE_CRATE_MID, SpecialType.FAKE_CRATE_HIGH,
            SpecialType.DECOY, SpecialType.FAKE_SOUND, SpecialType.MIMIC, SpecialType.FAKE_FLARE));
        TAGS.put(Tag.BOOST, EnumSet.of(SpecialType.SPRING_SHOES, SpecialType.SILENT_BOOTS, SpecialType.ICE_SKATES,
            SpecialType.ICE_SKATES_ALL, SpecialType.GAMBLER_ROD, SpecialType.GAMBLER_ROD_PLUS, SpecialType.PHASE_TUNNEL,
            SpecialType.WARP_PEARL));
    }

    private AiGadgetEvaluator() {}

    static Set<SpecialType> of(Tag tag) { return TAGS.get(tag); }

    static boolean supported(SpecialType type) {
        for (Set<SpecialType> s : TAGS.values()) if (s.contains(type)) return true;
        return false;
    }
}
