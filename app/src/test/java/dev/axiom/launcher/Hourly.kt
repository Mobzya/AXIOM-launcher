package dev.axiom.launcher

import kotlin.math.*
import kotlin.random.Random
internal data class ScheduleDecision(val preset:CosmicPreset,val bucket:Long)
internal class HourlySceneCycle {
    private var lastBucket:Long?=null
    fun check(bucket:Long,current:CosmicPreset,pool:List<CosmicPreset>,enabled:Boolean):ScheduleDecision? {
        if(!enabled){lastBucket=null;return null}
        val before=lastBucket;lastBucket=bucket
        if(before==null || before==bucket)return null
        val choices=pool.distinct().ifEmpty {CosmicPreset.entries.toList()}
        val index=choices.indexOf(current)
        // Missed hours advance the sequence once to the current bucket; no burst
        // of expensive scene reloads on resume or a changed wall clock.
        val steps=abs(bucket-before).coerceAtLeast(1).coerceAtMost(choices.size.toLong())
        val next=choices[((index+steps)%choices.size).toInt()]
        return ScheduleDecision(next,bucket)
    }
}

