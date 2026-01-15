package com.example.contracts

import java.time.LocalDate

/**
 * Represents a value that may change over time (stochastic process).
 */
sealed class Observable<out T>

data class Const<T>(val value: T) : Observable<T>()
data class Lift<T, R>(val obs: Observable<T>, val f: (T) -> R) : Observable<R>()
data class Lift2<T1, T2, R>(val obs1: Observable<T1>, val obs2: Observable<T2>, val f: (T1, T2) -> R) : Observable<R>()
class DateObs : Observable<LocalDate>() {
    override fun equals(other: Any?): Boolean = other is DateObs
    override fun hashCode(): Int = javaClass.hashCode()
}
// Represents a lookup for an external market value (e.g. stock price)
data class Lookup(val name: String) : Observable<Double>()

// Helper functions for easy composition
fun <T> constant(value: T) = Const(value)
fun <T, R> Observable<T>.map(f: (T) -> R) = Lift(this, f)
fun <T1, T2, R> map2(o1: Observable<T1>, o2: Observable<T2>, f: (T1, T2) -> R) = Lift2(o1, o2, f)

// Math operators for Double Observables
operator fun Observable<Double>.plus(other: Observable<Double>) = map2(this, other) { a, b -> a + b }
operator fun Observable<Double>.minus(other: Observable<Double>) = map2(this, other) { a, b -> a - b }
operator fun Observable<Double>.times(other: Observable<Double>) = map2(this, other) { a, b -> a * b }
operator fun Observable<Double>.div(other: Observable<Double>) = map2(this, other) { a, b -> a / b }

// Comparison for date/numeric logic (returns boolean observable)
fun Observable<Double>.gt(other: Observable<Double>) = map2(this, other) { a, b -> a > b }
fun Observable<LocalDate>.atAfter(date: LocalDate) = this.map { it >= date }
