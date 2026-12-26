-- 護甲電池狀態機（原創）：取出 → 閒置 → 使用（舉到胸前往內按壓）→ 回閒置；任何時候收起。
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

local function runPutAwayAnimation(context)
    local put_away_time = context:getPutAwayTime()
    local track = mainTrack(context)
    context:runAnimation("put_away", track, false, PLAY_ONCE_HOLD, put_away_time * 0.5)
    context:setAnimationProgress(track, 1, true)
    context:adjustAnimationProgress(track, -put_away_time, false)
end

local main_track_states = { start = {}, idle = {}, using = {}, final = {} }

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
        context:runAnimation("use", mainTrack(context), false, PLAY_ONCE_HOLD, 0.15)
        return this.main_track_states.using
    end
end

-- 使用中：動畫進度＝使用進度（0～1），一路把物品壓進胸口，進度滿時完全壓入
function main_track_states.using.update(this, context)
    if not context:isUsing() then
        context:trigger("end_use")
    else
        local p = context:getUsingProgress()
        if p > 0.999 then p = 0.999 end
        context:setAnimationProgress(mainTrack(context), p, true)
    end
end

function main_track_states.using.transition(this, context, input)
    if input == INPUT_PUT_AWAY then
        runPutAwayAnimation(context)
        return this.main_track_states.final
    elseif input == "end_use" then
        local track = mainTrack(context)
        context:stopAnimation(track)
        if context:getStackCount() > 0 then
            context:runAnimation("draw", track, false, PLAY_ONCE_STOP, 0)
        end
        return this.main_track_states.idle
    end
end

local M = {
    track_line_top = track_line_top,
    STATIC_TRACK_LINE = STATIC_TRACK_LINE,
    base_track_state = base_track_state,
    main_track_states = main_track_states,
}

function M:initialize(context)
    context:ensureTrackLineSize(track_line_top.value)
    context:ensureTracksAmount(STATIC_TRACK_LINE, static_track_top.value)
end

function M:exit(context) end

function M:states()
    return { self.base_track_state, self.main_track_states.start }
end

return M
