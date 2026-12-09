package com.provinggrounds.ui;

import com.provinggrounds.core.StairStepAssist;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.components.toasts.TutorialToast;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FogType;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V067StairSoundDeclutterFogTest.java  目的: 下樓腳步聲、成就／教學提示停用、原版迷霧移除。 */
class V067StairSoundDeclutterFogTest {

    @Test
    void missedStepIsFilledOnlyWhenWalkingDownFromTheGround() {
        assertTrue(StairStepAssist.isMissedDownStep(true, false, -0.25, 2.1f, 2.0f), "下樓離地：補");
        assertTrue(StairStepAssist.isMissedDownStep(true, false, 0.0, 2.1f, 2.0f), "貼地後第一個移動沒有垂直量：補");
        assertFalse(StairStepAssist.isMissedDownStep(true, true, -0.08, 2.1f, 2.0f), "接地：原版自己出聲");
        assertFalse(StairStepAssist.isMissedDownStep(false, false, -0.25, 2.1f, 2.0f), "跳躍／墜落途中：不補");
        assertFalse(StairStepAssist.isMissedDownStep(true, false, 0.42, 2.1f, 2.0f), "起跳或上升：不補");
        assertFalse(StairStepAssist.isMissedDownStep(true, false, -0.25, 1.9f, 2.0f), "步距未到：不補");
    }

    @Test
    void onlyAdvancementRecipeAndTutorialToastsAreBlocked() {
        assertTrue(ClientVanillaDeclutter.isBlockedToast(AdvancementToast.class));
        assertTrue(ClientVanillaDeclutter.isBlockedToast(RecipeToast.class));
        assertTrue(ClientVanillaDeclutter.isBlockedToast(TutorialToast.class));
        assertFalse(ClientVanillaDeclutter.isBlockedToast(SystemToast.class));
    }

    @Test
    void distanceAndWaterFogAreClearedButBlindingFogStays() {
        assertTrue(ClientClearView.shouldClear(FogType.ATMOSPHERIC, false));
        assertTrue(ClientClearView.shouldClear(FogType.WATER, false));
        assertFalse(ClientClearView.shouldClear(FogType.ATMOSPHERIC, true), "失明／黑暗保留");
        assertFalse(ClientClearView.shouldClear(FogType.LAVA, false));
        assertFalse(ClientClearView.shouldClear(FogType.POWDER_SNOW, false));

        FogData fog = new FogData();
        fog.skyEnd = 192.0f;
        ClientClearView.clear(fog);
        float farthestVisible = 32 * 16 * 2.0f;
        assertTrue(fog.environmentalStart > farthestVisible && fog.renderDistanceStart > farthestVisible);
        assertTrue(fog.environmentalEnd > fog.environmentalStart && fog.renderDistanceEnd > fog.renderDistanceStart);
        assertEquals(192.0f, fog.skyEnd, "天空漸層不動");

        assertEquals(1024.0f, ClientClearView.effectBaseFar(fog.environmentalEnd), "毒氣／暴雪漸變起點不受清霧影響");
        assertEquals(0.0f, ClientClearView.effectBaseNear(fog.environmentalStart));
    }

    /** mixins.json 是 required=false，注入寫錯不會報錯，所以直接確認處理方法真的併進原版類別。 */
    @Test
    void mixinsAreActuallyAppliedToVanillaClasses() {
        for (String name : new String[] { "provinggrounds$stairStepRemember", "provinggrounds$stairStepDown" }) {
            assertTrue(hasMethod(Entity.class, name), name);
        }
        for (String name : new String[] { "provinggrounds$noAward", "provinggrounds$noTriggers", "provinggrounds$neverVisible" }) {
            assertTrue(hasMethod(PlayerAdvancements.class, name), name);
        }
    }

    private static boolean hasMethod(Class<?> type, String name) {
        return Arrays.stream(type.getDeclaredMethods()).anyMatch(m -> m.getName().contains(name));
    }
}
