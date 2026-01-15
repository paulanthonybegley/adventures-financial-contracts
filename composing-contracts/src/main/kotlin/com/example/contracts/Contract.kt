package com.example.contracts

import java.time.LocalDate

/**
 * Recursive definition of a Financial Contract.
 */
sealed class Contract

object Zero : Contract()
data class One(val currency: String) : Contract()
data class Give(val contract: Contract) : Contract()
data class And(val c1: Contract, val c2: Contract) : Contract()
data class Or(val c1: Contract, val c2: Contract) : Contract()
data class Cond(val condition: Observable<Boolean>, val c1: Contract, val c2: Contract) : Contract()
data class Scale(val obs: Observable<Double>, val contract: Contract) : Contract()
data class When(val date: LocalDate, val contract: Contract) : Contract()
data class Anytime(val date: LocalDate, val contract: Contract) : Contract() // Approximating 'Anytime' as American Option logic

// Helper constructors for cleaner DSL
fun zero() = Zero
fun one(currency: String) = One(currency)
fun Contract.give() = Give(this)
infix fun Contract.and(other: Contract) = And(this, other)
infix fun Contract.or(other: Contract) = Or(this, other)
fun cond(condition: Observable<Boolean>, c1: Contract, c2: Contract) = Cond(condition, c1, c2)
fun scale(obs: Observable<Double>, contract: Contract) = Scale(obs, contract)
fun at(date: LocalDate, contract: Contract) = When(date, contract)
fun anytime(date: LocalDate, contract: Contract) = Anytime(date, contract)

// Convenience for standard instruments
fun zcb(date: LocalDate, notional: Double, currency: String) =
    at(date, scale(constant(notional), one(currency)))

fun option(contract: Contract) = contract or zero()

fun europeanCall(date: LocalDate, underlying: Observable<Double>, strike: Double, currency: String): Contract {
    // Acquire the difference between underlying and strike at date, or nothing.
    // Ideally: (Underlying - Strike) U 0
    // But in this combinator logic: Scale(Underlying, One) and Scale(Strike, One)
    // Buy = And(Assets, Give(Money))
    val underlyingAsset = scale(underlying, one(currency))
    val strikePayment = scale(constant(strike), one(currency))
    val diff = underlyingAsset and strikePayment.give()
    return at(date, option(diff))
}

fun americanCall(date: LocalDate, underlying: Observable<Double>, strike: Double, currency: String): Contract {
    val underlyingAsset = scale(underlying, one(currency))
    val strikePayment = scale(constant(strike), one(currency))
    val diff = underlyingAsset and strikePayment.give()
    return anytime(date, option(diff))
}

