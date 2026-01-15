package com.example.contracts

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import java.util.Random

// --- Interfaces for Strategy Pattern ---

interface ValuationStrategy {
    fun valuate(contract: Contract, spotPrices: Map<String, Double>): Double
}

// --- Binomial Lattice Strategy ---

/**
 * Represents a value distribution over time.
 * steps[i] is an array of size i+1 representing possible values at time step i.
 */
data class Lattice(val values: List<List<Double>>) {
    operator fun plus(other: Lattice): Lattice = combine(other) { a, b -> a + b }
    operator fun minus(other: Lattice): Lattice = combine(other) { a, b -> a - b }
    operator fun times(other: Lattice): Lattice = combine(other) { a, b -> a * b }
    
    private fun combine(other: Lattice, op: (Double, Double) -> Double): Lattice {
        val newSteps = values.zip(other.values).map { (row1, row2) ->
            row1.zip(row2).map { (v1, v2) -> op(v1, v2) }
        }
        return Lattice(newSteps)
    }
}

class LatticeEnvironment(
    val start: LocalDate,
    val steps: Int,
    val timeStepDays: Long = 1,
    val riskFreeRate: Double,
    val volatility: Double
) {
    val dt = timeStepDays / 365.0
    val u = exp(volatility * sqrt(dt))
    val d = 1.0 / u
    val p = (exp(riskFreeRate * dt) - d) / (u - d)
    val discount = exp(-riskFreeRate * dt)

    fun spotLattice(initialPrice: Double): Lattice {
        val tree = ArrayList<List<Double>>()
        for (i in 0..steps) {
            val level = ArrayList<Double>()
            for (j in 0..i) {
                val price = initialPrice * u.pow(j) * d.pow(i - j)
                level.add(price)
            }
            tree.add(level)
        }
        return Lattice(tree)
    }
    
    fun constLattice(k: Double): Lattice {
        val tree = (0..steps).map { i -> List(i + 1) { k } }
        return Lattice(tree)
    }
    
    fun <T> evalObs(obs: Observable<T>, spotPrices: Map<String, Lattice>): Lattice {
        return when (obs) {
            is Const -> {
                val v = obs.value as Double
                constLattice(v)
            }
            is Lookup -> spotPrices[obs.name] ?: constLattice(0.0)
            is Lift2<*, *, *> -> {
                val o1 = evalObs(obs.obs1 as Observable<Double>, spotPrices)
                val o2 = evalObs(obs.obs2 as Observable<Double>, spotPrices)
                val resultSteps = o1.values.zip(o2.values).map { (r1, r2) ->
                    r1.zip(r2).map { (v1, v2) -> 
                        val fn = (obs as Lift2<Double, Double, Double>).f
                        fn(v1, v2)
                    }
                }
                Lattice(resultSteps)
            }
            else -> constLattice(0.0)
        }
    }
}

class BinomialLatticeStrategy(val env: LatticeEnvironment) : ValuationStrategy {

    override fun valuate(contract: Contract, spotPrices: Map<String, Double>): Double {
        // Convert Map<String, Double> to Map<String, Lattice>
        val spotLattices = spotPrices.mapValues { env.spotLattice(it.value) }
        val resultLattice = valuateRecursive(contract, spotLattices)
        // Value at t=0 is the first element
        return resultLattice.values[0][0]
    }

    private fun valuateRecursive(c: Contract, spotPrices: Map<String, Lattice>): Lattice {
        return when (c) {
            is Zero -> env.constLattice(0.0)
            is One -> env.constLattice(1.0)
            is Give -> {
                val l = valuateRecursive(c.contract, spotPrices)
                env.constLattice(0.0) - l
            }
            is Scale -> {
                val obsL = env.evalObs(c.obs, spotPrices)
                val contL = valuateRecursive(c.contract, spotPrices)
                obsL * contL
            }
            is And -> valuateRecursive(c.c1, spotPrices) + valuateRecursive(c.c2, spotPrices)
            is Or -> {
                val l1 = valuateRecursive(c.c1, spotPrices)
                val l2 = valuateRecursive(c.c2, spotPrices)
                val merged = l1.values.zip(l2.values).map { (row1, row2) ->
                    row1.zip(row2).map { (v1, v2) -> max(v1, v2) }
                }
                Lattice(merged)
            }
            is When -> {
                val targetDate = c.date
                val daysDiff = ChronoUnit.DAYS.between(env.start, targetDate)
                val targetStep = (daysDiff / env.timeStepDays).toInt()
                
                if (targetStep > env.steps) return env.constLattice(0.0)
                if (targetStep < 0) return env.constLattice(0.0)

                val innerL = valuateRecursive(c.contract, spotPrices)
                
                val newValues = ArrayList<List<Double>>(env.steps + 1)
                for (i in 0..env.steps) newValues.add(emptyList())

                if (targetStep <= env.steps) {
                   newValues[targetStep] = innerL.values[targetStep]
                }
                
                for (i in targetStep - 1 downTo 0) {
                    val nextLayer = newValues[i + 1]
                    val derivedLayer = ArrayList<Double>()
                    for (j in 0..i) {
                         val valUp = nextLayer[j + 1]
                         val valDown = nextLayer[j]
                         val expected = env.p * valUp + (1 - env.p) * valDown
                         derivedLayer.add(expected * env.discount)
                    }
                    newValues[i] = derivedLayer
                }
                for (i in targetStep + 1..env.steps) {
                    newValues[i] = List(i + 1) { 0.0 }
                }
                Lattice(newValues)
            }
            is Anytime -> {
                val targetDate = c.date
                val daysDiff = ChronoUnit.DAYS.between(env.start, targetDate)
                val endStep = (daysDiff / env.timeStepDays).toInt().coerceAtMost(env.steps)
                
                val innerL = valuateRecursive(c.contract, spotPrices)
                
                val newValues = ArrayList<List<Double>>(env.steps + 1)
                 for (i in 0..env.steps) newValues.add(emptyList())

                if (endStep <= env.steps) {
                    newValues[endStep] = innerL.values[endStep]
                }
                
                for (i in endStep - 1 downTo 0) {
                    val nextLayer = newValues[i + 1]
                    val derivedLayer = ArrayList<Double>()
                    for (j in 0..i) {
                         val valUp = nextLayer[j + 1]
                         val valDown = nextLayer[j]
                         val holdValue = (env.p * valUp + (1 - env.p) * valDown) * env.discount
                         val exerciseValue = innerL.values[i][j]
                         derivedLayer.add(max(holdValue, exerciseValue))
                    }
                    newValues[i] = derivedLayer
                }
                 for (i in endStep + 1..env.steps) {
                     newValues[i] = List(i + 1) { 0.0 }
                 }
                 Lattice(newValues)
            }
            else -> env.constLattice(0.0)
        }
    }
}

// --- Monte Carlo Strategy ---

class MonteCarloStrategy(
    val start: LocalDate,
    val numPaths: Int,
    val riskFreeRate: Double,
    val volatility: Double
) : ValuationStrategy {

    override fun valuate(contract: Contract, spotPrices: Map<String, Double>): Double {
        var totalValue = 0.0
        val rnd = Random()

        for (i in 0 until numPaths) {
            totalValue += valuatePath(contract, spotPrices, rnd)
        }
        return totalValue / numPaths
    }

    private fun valuatePath(contract: Contract, initialPrices: Map<String, Double>, rnd: Random): Double {
        // Evaluate recursively. 
        // For 'When' and 'Anytime', we need to simulate the price at that future date.
        // Problem: The recursive structure doesn't maintain 'state' easily across time jumps.
        // We need an Environment that provides "Price at Date T".
        // In MC, we usually generate the path upfront or on demand.
        // For simplicity: We will simulate on demand using geometric brownian motion from Start -> Date.
        
        return eval(contract, initialPrices, start, rnd)
    }

    private fun eval(c: Contract, prices: Map<String, Double>, currentDate: LocalDate, rnd: Random): Double {
        return when (c) {
            is Zero -> 0.0
            is One -> 1.0
            is Give -> -eval(c.contract, prices, currentDate, rnd)
            is And -> eval(c.c1, prices, currentDate, rnd) + eval(c.c2, prices, currentDate, rnd)
            is Or -> max(eval(c.c1, prices, currentDate, rnd), eval(c.c2, prices, currentDate, rnd))
            is Scale -> {
                // Evaluate observable at currentDate
                // Simplification based on Observables supported:
                val obsVal = when(val o = c.obs) {
                    is Const -> o.value
                    is Lookup -> prices[o.name] ?: 0.0
                    // Handle Lifts if necessary, but keep it simple
                    else -> 0.0 
                }
                obsVal * eval(c.contract, prices, currentDate, rnd)
            }
            is When -> {
                // Discount back from T to currentDate
                val T = ChronoUnit.DAYS.between(currentDate, c.date) / 365.0
                if (T <= 0) return eval(c.contract, prices, currentDate, rnd)
                
                // Simulate prices at T
                // S_T = S_0 * exp( (r - 0.5*sigma^2)*T + sigma*sqrt(T)*Z )
                // Note: 'prices' here are at 'currentDate'.
                val nextPrices = prices.mapValues { (_, S) ->
                    val drift = (riskFreeRate - 0.5 * volatility * volatility) * T
                    val shock = volatility * sqrt(T) * rnd.nextGaussian()
                    S * exp(drift + shock)
                }
                
                val futureVal = eval(c.contract, nextPrices, c.date, rnd)
                // Discount
                futureVal * exp(-riskFreeRate * T)
            }
            is Anytime -> {
                // MC cannot easily handle American options (need Longstaff-Schwartz).
                // Treat as European (Exercise at expiry) for approximation/lower bound.
                 val T = ChronoUnit.DAYS.between(currentDate, c.date) / 365.0
                if (T <= 0) return eval(c.contract, prices, currentDate, rnd)
                
                val nextPrices = prices.mapValues { (_, S) ->
                    val drift = (riskFreeRate - 0.5 * volatility * volatility) * T
                    val shock = volatility * sqrt(T) * rnd.nextGaussian()
                    S * exp(drift + shock)
                }
                
                val futureVal = eval(c.contract, nextPrices, c.date, rnd)
                futureVal * exp(-riskFreeRate * T)
            }
            is Cond -> {
                 // Evaluate condition at current date (simplification)
                 // Or evolve if condition depends on future? 
                 // The 'When' block evolves. Here assuming Cond is instantaneous logic.
                 val condVal = true // TODO: Evaluate observable boolean properly
                 if(condVal) eval(c.c1, prices, currentDate, rnd) else eval(c.c2, prices, currentDate, rnd)
            }
        }
    }
}
