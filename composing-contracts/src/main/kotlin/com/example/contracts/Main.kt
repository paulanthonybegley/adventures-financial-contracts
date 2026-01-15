package com.example.contracts

import java.time.LocalDate

fun main() {
    val today = LocalDate.now()
    val expiry = today.plusDays(90) // 3 months
    
    println("--- Composing Contracts: Lattice vs Monte Carlo ---")
    println("Today: $today")
    println("Expiry: $expiry")
    
    val riskFree = 0.05
    val volatility = 0.30

    // Setup Strategies
    val latticeStrategy = BinomialLatticeStrategy(
        LatticeEnvironment(
            start = today,
            steps = 90,
            riskFreeRate = riskFree,
            volatility = volatility
        )
    )
    
    val mcStrategy = MonteCarloStrategy(
        start = today,
        numPaths = 10000,
        riskFreeRate = riskFree,
        volatility = volatility
    )
    
    val msftSpot = 100.0
    val spotPrices = mapOf("MSFT" to msftSpot)

    println("Params: r=$riskFree, vol=$volatility, Spot=$msftSpot")

    // 1. European Call Option
    val strike = 100.0
    val msftObs = Lookup("MSFT")
    
    val euroCall = europeanCall(expiry, msftObs, strike, "USD")
    
    val latticeVal = latticeStrategy.valuate(euroCall, spotPrices)
    val mcVal = mcStrategy.valuate(euroCall, spotPrices)
    
    println("\n1. European Call Option (MSFT)")
    println("   Lattice Value:     $latticeVal")
    println("   Monte Carlo Value: $mcVal")
    println("   Difference:        ${Math.abs(latticeVal - mcVal)}")

    // 2. American Placebo (American contracts in MC are approximated as European)
    // We should see Lattice > MC for American Put
    
    fun americanPut(date: LocalDate, underlying: Observable<Double>, strike: Double, currency: String): Contract {
        val underlyingAsset = scale(underlying, one(currency))
        val strikePayment = scale(constant(strike), one(currency))
        val diff = strikePayment and underlyingAsset.give()
        return anytime(date, option(diff))
    }

    val amPutContract = americanPut(expiry, msftObs, strike, "USD")
    val amLatticeVal = latticeStrategy.valuate(amPutContract, spotPrices)
    val amMcVal = mcStrategy.valuate(amPutContract, spotPrices) // Note: This will treat it as European!

    println("\n2. American Put Option")
    println("   Lattice Value (True American): $amLatticeVal")
    println("   Monte Carlo Value (European*): $amMcVal")
    println("   *Standard MC treats Anytime as When (European lower bound)")
    
    if (amLatticeVal > amMcVal) {
         println("   SUCCESS: Lattice correctly identifies early exercise premium.")
    }
}

