package com.sparkdecision.app.domain

enum class OrderType { SHOPPING, CURBSIDE, UNKNOWN }

fun String.toOrderType(): OrderType = when {
    contains("shop", ignoreCase = true) -> OrderType.SHOPPING
    contains("curbside", ignoreCase = true) -> OrderType.CURBSIDE
    else -> OrderType.UNKNOWN
}
