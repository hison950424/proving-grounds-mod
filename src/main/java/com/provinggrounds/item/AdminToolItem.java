package com.provinggrounds.item;

import com.provinggrounds.admin.AdminTools;
import com.provinggrounds.admin.FloatText;
import com.provinggrounds.admin.SpawnPointView;
import com.provinggrounds.admin.build.BuildingBlueprint;
import com.provinggrounds.admin.build.BuildingCatalog;
import com.provinggrounds.network.BuildingPacket;
import com.provinggrounds.network.FloatTextPacket;
import com.provinggrounds.network.PGNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/**
 * 檔案: AdminToolItem.java
 * 目的: 五個管理員工具物品（計畫書 B6～B10），右鍵使用。只有 OP 或創造模式能用（伺服器端檢查），
 *   一般玩家右鍵沒有效果並提示「沒有權限」。不可堆疊，只放在創造模式「PG 管理工具」分頁與 /pg give tool，不進戰利品箱。
 */
public class AdminToolItem extends Item {

    public enum Tool {
        FLOAT_TEXT("float_text", "右鍵：輸入文字，在你的位置建立浮空文字（支援 & 色碼，最多 100 字）"),
        TEXT_ERASER("text_eraser", "右鍵：刪除離你最近的一個浮空文字"),
        SPAWN_PLACER("spawn_placer", "右鍵：在準星指向的方塊新增箱子生成點（最遠 16 格，綠色預覽框）"),
        SPAWN_VIEWER("spawn_viewer", "右鍵：顯示／隱藏所有箱子生成點（只有你看得到）"),
        TEXT_UNDO("text_undo", "右鍵：復原最近一次刪除的浮空文字（再按一次復原前一筆）"),
        SPAWN_REMOVER("spawn_remover", "右鍵：刪除準星指向的箱子生成點（最遠 16 格，紅色鎖定預覽框）"),
        CRATE_CONVERTER("crate_converter", "右鍵：選擇地圖，把舊資料包的箱子標記轉換成箱子生成點"),
        MAP_PAINTER("map_painter", "右鍵：選擇地圖，重新繪製大地圖／小地圖的圖片"),
        BUILDING_PLACER("building_placer", "右鍵：在前方生成建築並自動登記物資點｜蹲下＋右鍵：選擇風格與大型建築"),
        BUILDING_UNDO("building_undo", "右鍵：復原最近一次放置的建築（含移除該次新增的物資點）"),
        ADMIN_PANEL("admin_panel", "右鍵：開啟管理員控制台（地圖生成／陰影修復／團隊場地／方塊還原與重載一鍵操作）"),
        AI_DEBUG("ai_debug", "右鍵：開關 AI 行為監控（只有 OP）｜準星對著 AI 右鍵：印出詳細資料");

        public final String id;
        public final String hint;

        Tool(String id, String hint) {
            this.id = id;
            this.hint = hint;
        }
    }

    private final Tool tool;

    public AdminToolItem(Tool tool, Properties props) {
        super(props.stacksTo(1).rarity(Rarity.EPIC));
        this.tool = tool;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide() || !(player instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        if (!AdminTools.allowed(p)) {
            p.sendSystemMessage(AdminTools.err("沒有權限（只有 OP 或創造模式能使用）。"));
            return InteractionResult.FAIL;
        }
        switch (tool) {
            case FLOAT_TEXT -> PGNetwork.sendTo(p, FloatTextPacket.openScreen());
            case TEXT_ERASER -> p.sendSystemMessage(FloatText.deleteNearest(p));
            case SPAWN_PLACER -> p.sendSystemMessage(AdminTools.addLootPointAtCrosshair(p));
            case SPAWN_VIEWER -> p.sendSystemMessage(SpawnPointView.toggle(p));
            case TEXT_UNDO -> p.sendSystemMessage(FloatText.undo(p.level().getServer()));
            case SPAWN_REMOVER -> p.sendSystemMessage(AdminTools.removeLootPointAtCrosshair(p));
            case CRATE_CONVERTER, MAP_PAINTER -> AdminTools.openMapPicker(p, tool);
            case BUILDING_PLACER -> {
                String tagId = com.provinggrounds.data.helper.PgItemDataHelper.getString(stack, BuildingCatalog.TOOL_NBT);
                String id = tagId.isEmpty() ? BuildingCatalog.selectedId(p.getUUID()) : tagId;
                if (p.isShiftKeyDown() || tagId.isEmpty() || BuildingCatalog.byId(tagId) == null) {
                    PGNetwork.sendTo(p, BuildingPacket.openUi(id, BuildingCatalog.undoCount()));
                } else {
                    p.sendSystemMessage(BuildingCatalog.place(p, id));
                }
            }
            case BUILDING_UNDO -> p.sendSystemMessage(BuildingCatalog.undo(p));
            case ADMIN_PANEL -> PGNetwork.sendTo(p, com.provinggrounds.network.AdminPanelPacket.open(p.level().getServer()));
            case AI_DEBUG -> com.provinggrounds.modes.br.ai.AiDebug.use(p);
        }
        p.getCooldowns().addCooldown(stack, 5);
        return InteractionResult.SUCCESS_SERVER;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        if (tool == Tool.BUILDING_PLACER) {
            String tagId = com.provinggrounds.data.helper.PgItemDataHelper.getString(stack, BuildingCatalog.TOOL_NBT);
            BuildingBlueprint bp = BuildingCatalog.byId(tagId);
            if (bp != null) {
                tooltip.accept(Component.literal("目前選擇：【" + bp.style().displayName + "】" + bp.name()
                    + "（" + bp.sizeText() + "，物資點 " + bp.lootCount() + " 個）").withStyle(ChatFormatting.GOLD));
            } else {
                tooltip.accept(Component.literal("尚未選定建築款式，右鍵先開啟選擇畫面").withStyle(ChatFormatting.YELLOW));
            }
        }
        tooltip.accept(Component.literal(tool.hint).withStyle(ChatFormatting.GRAY));
        tooltip.accept(Component.literal("只有 OP 或創造模式能使用").withStyle(ChatFormatting.DARK_GRAY));
    }
}
