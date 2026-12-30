package com.example.studyflow

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 受限表达式求值：只接受数字、变量 x、常量 pi/e、+ - * / ^、括号和白名单函数，
 * 用于对模型给出的等式做数值代入核对。不执行任何外部代码。
 */
internal object MathExpression {
    private const val MAX_TOKENS = 120
    private const val MAX_DEPTH = 32
    private val functions = mapOf<String, (Double) -> Double>(
        "sin" to ::sin, "cos" to ::cos, "tan" to ::tan,
        "exp" to ::exp, "ln" to ::ln, "sqrt" to ::sqrt, "abs" to ::abs
    )
    private val constants = mapOf("pi" to Math.PI, "e" to Math.E)

    fun evaluate(source: String, x: Double): Double {
        require(source.length in 1..200) { "表达式长度无效。" }
        val tokens = tokenize(source)
        val parser = Parser(tokens, x)
        val value = parser.expression(0)
        parser.expectEnd()
        require(value.isFinite()) { "表达式结果不是有限数值。" }
        return value
    }

    private sealed interface Token {
        data class Number(val value: Double) : Token
        data class Name(val text: String) : Token
        data class Symbol(val char: Char) : Token
    }

    private fun tokenize(source: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var index = 0
        while (index < source.length) {
            val char = source[index]
            when {
                char.isWhitespace() -> index++
                char.isDigit() || char == '.' -> {
                    val start = index
                    var dots = 0
                    while (index < source.length && (source[index].isDigit() || source[index] == '.')) {
                        if (source[index] == '.') dots++
                        index++
                    }
                    val text = source.substring(start, index)
                    require(dots <= 1 && text.any(Char::isDigit)) { "表达式含有无效数字。" }
                    val value = text.toDoubleOrNull() ?: throw IllegalArgumentException("表达式含有无效数字。")
                    require(value.isFinite() && abs(value) <= 1e6) { "表达式数字超出范围。" }
                    tokens += Token.Number(value)
                }
                char.isLetter() -> {
                    val start = index
                    while (index < source.length && source[index].isLetter()) index++
                    tokens += Token.Name(source.substring(start, index).lowercase())
                }
                char in "+-*/^()" -> {
                    tokens += Token.Symbol(char)
                    index++
                }
                else -> throw IllegalArgumentException("表达式含有不支持的符号。")
            }
            require(tokens.size <= MAX_TOKENS) { "表达式过于复杂。" }
        }
        require(tokens.isNotEmpty()) { "表达式为空。" }
        return tokens
    }

    private class Parser(private val tokens: List<Token>, private val x: Double) {
        private var position = 0

        fun expectEnd() = require(position == tokens.size) { "表达式结尾有多余内容。" }

        fun expression(depth: Int): Double {
            require(depth <= MAX_DEPTH) { "表达式嵌套过深。" }
            var value = term(depth)
            while (true) {
                val symbol = (tokens.getOrNull(position) as? Token.Symbol)?.char ?: return value
                if (symbol != '+' && symbol != '-') return value
                position++
                val right = term(depth)
                value = if (symbol == '+') value + right else value - right
            }
        }

        private fun term(depth: Int): Double {
            var value = unary(depth)
            while (true) {
                val symbol = (tokens.getOrNull(position) as? Token.Symbol)?.char ?: return value
                if (symbol != '*' && symbol != '/') return value
                position++
                val right = unary(depth)
                require(symbol != '/' || right != 0.0) { "表达式出现除以零。" }
                value = if (symbol == '*') value * right else value / right
            }
        }

        private fun unary(depth: Int): Double {
            val symbol = (tokens.getOrNull(position) as? Token.Symbol)?.char
            if (symbol == '-' || symbol == '+') {
                position++
                val value = unary(depth + 1)
                return if (symbol == '-') -value else value
            }
            return power(depth)
        }

        private fun power(depth: Int): Double {
            val base = atom(depth)
            val symbol = (tokens.getOrNull(position) as? Token.Symbol)?.char
            if (symbol != '^') return base
            position++
            val exponent = unary(depth + 1)
            val result = Math.pow(base, exponent)
            require(result.isFinite()) { "表达式幂运算超出范围。" }
            return result
        }

        private fun atom(depth: Int): Double {
            val token = tokens.getOrNull(position) ?: throw IllegalArgumentException("表达式不完整。")
            position++
            return when (token) {
                is Token.Number -> token.value
                is Token.Name -> {
                    if (token.text == "x") return x
                    constants[token.text]?.let { return it }
                    val function = functions[token.text] ?: throw IllegalArgumentException("表达式含有不支持的函数或变量。")
                    val next = (tokens.getOrNull(position) as? Token.Symbol)?.char
                    require(next == '(') { "函数调用缺少括号。" }
                    position++
                    val argument = expression(depth + 1)
                    val close = (tokens.getOrNull(position) as? Token.Symbol)?.char
                    require(close == ')') { "函数调用括号不完整。" }
                    position++
                    function(argument)
                }
                is Token.Symbol -> {
                    require(token.char == '(') { "表达式含有意外符号。" }
                    val value = expression(depth + 1)
                    val close = (tokens.getOrNull(position) as? Token.Symbol)?.char
                    require(close == ')') { "括号不完整。" }
                    position++
                    value
                }
            }
        }
    }
}
