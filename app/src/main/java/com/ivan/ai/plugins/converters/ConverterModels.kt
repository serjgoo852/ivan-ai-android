package com.ivan.ai.plugins.converters

data class ConverterUnit(
    val id: String,
    val title: String,
    val symbol: String,
    val aliases: List<String>,
    val factor: Double,
    val offset: Double = 0.0,
    val titleEn: String = ""
)
data class ConverterCategory(
    val id: String,
    val title: String,
    val units: List<ConverterUnit>,
    val titleEn: String = ""
)
data class ConverterCommand(val categoryId: String, val value: Double, val fromUnit: ConverterUnit, val toUnit: ConverterUnit)
