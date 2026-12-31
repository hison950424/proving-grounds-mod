-- 特殊道具丟出類狀態機（由破片手榴彈的改來，沒有拔銷）：取出 → 閒置 → 握住 → 丟出 → 再取出。原註解：取出 → 閒置 → 拔銷 → 掐住（高拋／低拋姿勢）→ 丟出 → 再取出。
local track_line_top = {value = 0}
local static_track_top = {value = 0}
local function increment(obj)
    obj.value = obj.value + 1
    return obj.value - 1
end

local STATIC_TRACK_LINE = increment(track_line_top)
local BASE_TRACK = increment(static_track_top)
local MAIN_TRACK = increment(static_track_top)

local function mainTrack(context)
    return context:getTrack(STATIC_TRACK_LINE, MAIN_TRACK)
end

-- 播放收起動畫：過渡時長取自物品的收起時間
-- name：idle 用 put_away；拔銷之後（左手已垂下）用 put_away_dn，左手直接往下收，不會先回待機位置而往上偏
local function runPutAwayAnimation(context, name)
    local put_away_time = context:getPutAwayTime()
    local track = mainTrack(context)
    context:runAnimation(name or "put_away", track, false, PLAY_ONCE_HOLD, put_away_time * 0.5)
    context:setAnimationProgress(track, 1, true)
    context:adjustAnimationProgress(track, -put_away_time, false)
end

local main_track_states = { start = {}, idle = {}, using = {}, using_hold = {}, after_use = {}, final = {}, holdLow = false }

local base_track_state = {}
function base_track_state.entry(this, context)
    context:runAnimation("static_idle", context:getTrack(STATIC_TRACK_LINE, BASE_TRACK), false, LOOP, 0)
end

function main_track_states.start.update(this, context)
    context:trigger(INPUT_DRAW)
end

function main_track_states.start.transition(this, context, input)
    if input == INPUT_DRAW then
        context:runAnimation("draw", mainTrack(context), false, PLAY_ONCE_STOP, 0)
        return this.main_track_states.idle
    end
end

function main_track_states.idle.update(this, context)
    if context:isUsing() then
        context:trigger("start_use")
    end
end

function main_track_states.idle.transition(this, context, input)
    if input == INPUT_PUT_AWAY then
        runPutAwayAnimation(context)
        return this.main_track_states.final
    elseif input == "start_use" then
        -- 特殊道具沒有插銷：按下直接進入握持姿勢（高拋／低拋），放開就丟
        this.main_track_states.holdLow = context:isLow()
        context:runAnimation(this.main_track_states.holdLow and "pin_hold_low" or "pin_hold", mainTrack(context), false, LOOP, 0.15)
        return this.main_track_states.using_hold
    end
end

function main_track_states.using.update(this, context)
    if not context:isUsing() then
        context:trigger("cancel")
    elseif context:getUsingTick() >= context:getPrepareTime() then
        context:trigger("pin_out")
    end
end

function main_track_states.using.transition(this, context, input)
    if input == INPUT_PUT_AWAY then
        runPutAwayAnimation(context, "put_away_dn")
        return this.main_track_states.final
    elseif input == "cancel" then
        context:stopAnimation(mainTrack(context))
        return this.main_track_states.idle
    elseif input == "pin_out" then
        this.main_track_states.holdLow = context:isLow()
        context:runAnimation(this.main_track_states.holdLow and "pin_hold_low" or "pin_hold", mainTrack(context), false, LOOP, 0.15)
        return this.main_track_states.using_hold
    end
end

function main_track_states.using_hold.update(this, context)
    if not context:isUsing() then
        context:trigger("throw")
    elseif context:isLow() ~= this.main_track_states.holdLow then
        context:trigger("switch_mode")
    end
end

function main_track_states.using_hold.transition(this, context, input)
    if input == INPUT_PUT_AWAY then
        runPutAwayAnimation(context, "put_away_dn")
        return this.main_track_states.final
    elseif input == "switch_mode" then
        this.main_track_states.holdLow = context:isLow()
        context:runAnimation(this.main_track_states.holdLow and "pin_hold_low" or "pin_hold", mainTrack(context), false, LOOP, 0.2)
        return this.main_track_states.using_hold
    elseif input == "throw" then
        local track = mainTrack(context)
        context:stopAnimation(track)
        context:runAnimation(this.main_track_states.holdLow and "throw_low" or "throw", track, false, PLAY_ONCE_HOLD, 0.01)
        return this.main_track_states.after_use
    end
end

function main_track_states.after_use.update(this, context)
    if context:isHolding(mainTrack(context)) then
        context:trigger("end_throw")
    end
end

function main_track_states.after_use.transition(this, context, input)
    if input == INPUT_PUT_AWAY then
        runPutAwayAnimation(context, "put_away_dn")
        return this.main_track_states.final
    elseif input == "end_throw" then
        if context:getStackCount() > 0 then
            local track = mainTrack(context)
            context:stopAnimation(track)
            context:runAnimation("draw", track, false, PLAY_ONCE_STOP, 0)
            return this.main_track_states.idle
        end
    end
end

-- 走路晃動（混合軌道，只動 root 骨，和 TaCZ 槍的 walk 同做法）：在地面按方向鍵時播 walk（衝刺播 run），進度跟 walkDist；否則回 move_idle
local BLENDING_TRACK_LINE = increment(track_line_top)
local MOVE_TRACK = 0

local move_state = { mode = -1 }
function move_state.entry(this, context)
    this.move_state.mode = -1
end
function move_state.update(this, context)
    local track = context:getTrack(BLENDING_TRACK_LINE, MOVE_TRACK)
    local st = this.move_state
    local mode = 0
    if context:isOnGround() and (context:isInputUp() or context:isInputDown() or context:isInputLeft() or context:isInputRight()) then
        mode = context:isSprinting() and 2 or 1
    end
    if mode ~= st.mode then
        st.mode = mode
        if mode == 0 then
            context:runAnimation("move_idle", track, true, LOOP, 0.35)
        else
            context:runAnimation(mode == 2 and "run" or "walk", track, true, LOOP, 0.35)
            context:anchorWalkDist()
        end
    end
    if mode ~= 0 then
        context:setAnimationProgress(track, (context:getWalkDist() % 2.0) / 2.0, true)
    end
end

local M = {
    move_state = move_state,
    track_line_top = track_line_top,
    STATIC_TRACK_LINE = STATIC_TRACK_LINE,
    base_track_state = base_track_state,
    main_track_states = main_track_states,
}

function M:initialize(context)
    context:ensureTrackLineSize(track_line_top.value)
    context:ensureTracksAmount(STATIC_TRACK_LINE, static_track_top.value)
    context:ensureTracksAmount(BLENDING_TRACK_LINE, 1)
    self.move_state.mode = -1
end

function M:exit(context) end

function M:states()
    return { self.base_track_state, self.main_track_states.start, self.move_state }
end

return M
