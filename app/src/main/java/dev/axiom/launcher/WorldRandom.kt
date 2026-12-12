package dev.axiom.launcher

import kotlin.random.Random

/** Explicit serializable SplitMix64 state for a world and its independent subsystems. */
internal class WorldRandom(var state:Long):Random() {
    override fun nextBits(bitCount:Int):Int {
        if(bitCount==0)return 0
        state+=-7046029254386353131L
        var z=state
        z=(z xor (z ushr 30))*-4658895280553007687L
        z=(z xor (z ushr 27))*-7723592293110705685L
        z=z xor (z ushr 31)
        return (z ushr (64-bitCount)).toInt()
    }
}
