package com.centyllion.expression

/**
 * Alphabet accepted in identifiers and formulas. Latin (ASCII) by default; when the
 * "locale alphabet" setting is active, letters of any script are accepted (Unicode letters).
 */
object IdentifierRules {
    var allowUnicode: Boolean = false
}

class Parser(
    val lexer: Lexer
) {

    fun errorMessage(expected: String, actual: String = lexer.peekTokenNotWith(Lexer.lineFeeds) ?: "EOF") =
        "Expecting $expected at line ${lexer.input.currentLine}, column ${lexer.input.currentColumn} but is '$actual'"

    fun parsingFailure(expected: String, actual: String = lexer.peekTokenNotWith(Lexer.lineFeeds) ?: "EOF"): Nothing {
        val position = lexer.position
        val message = errorMessage(expected, actual)
        throw ParsingException(position, position + actual, message)
    }

    val identifierFirstCharacters: Array<Char> = Lexer.lowercaseLetters + Lexer.uppercaseLetters + '_'

    // le point n'est pas un caractère de nom : c'est l'opérateur du produit scalaire (v . w).
    // La seule exception est `as.numeric`, lue comme un seul nom (voir readIdentifier).
    val identifierCharacters: Array<Char> = Lexer.lowercaseLetters + Lexer.uppercaseLetters + Lexer.digits + '_'

    private fun identifierPredicate(i: Int, c: Char): Boolean {
        if (IdentifierRules.allowUnicode) {
            return if (i <= 0) c.isLetter() || c == '_' else c.isLetterOrDigit() || c == '_'
        }
        return (if (i <= 0) identifierFirstCharacters else identifierCharacters).any { it == c }
    }

    fun peekIdentifier(): Boolean =
        lexer.peekTokenWith(::identifierPredicate) != null

    /** Reads an identifier. If the identifier is not valid it creates an error. */
    fun readIdentifier(): IdentifierNode =
        lexer.position.let { position ->
            val name = lexer.tokenWith(predicate = ::identifierPredicate)
                ?.let { base ->
                    // `as.numeric` est le seul nom qui porte un point : on l'assemble ici pour que
                    // le point reste, partout ailleurs, l'opérateur du produit scalaire
                    if (base == "as" && lexer.peekToken(".") != null) {
                        lexer.token(".")
                        base + "." + (lexer.tokenWith(predicate = ::identifierPredicate) ?: "")
                    } else base
                }
                ?: parsingFailure("variable")
            IdentifierNode(position, lexer.clearPreviousEmptySpace(), name)
        }

    /** Reads given token. If the token isn't found it creates an error. */
    fun readToken(token: String): TokenNode =
        lexer.position.let { position ->
            lexer.token(token)
                ?.let { TokenNode(position, lexer.clearPreviousEmptySpace(), it) }
                ?: parsingFailure(token)
        }

    /** Reads one of the given keyword. If none of the keywords if found, creates an error node. */
    fun readOneOfTokens(tokens: List<String>): TokenNode =
        lexer.position.let { position ->
            tokens.asSequence().mapNotNull { lexer.token(it) }.firstOrNull()
                // create the Node for keyword
                ?.let { TokenNode(position, lexer.clearPreviousEmptySpace(), it) }
            // no keyword found, create error node
                ?: parsingFailure("one of tokens '${tokens.joinToString()}'")
        }

    /** Creates a LiteralNode with given token block construction. */
    fun literal(token: () -> String): LiteralNode {
        val position = lexer.position
        val read = token()
        return LiteralNode(position, lexer.clearPreviousEmptySpace(), read)
    }

    /**
     * Lit un littéral de chaîne, guillemets compris, et rend son contenu. Les séquences `\"`,
     * `\\`, `\n` et `\t` sont reconnues ; tout autre caractère suit le guillemet littéralement.
     */
    fun readQuotedText(): String {
        lexer.input.skip() // guillemet ouvrant
        val content = StringBuilder()
        var current = lexer.input.peekAt()
        while (current != null && current != '"') {
            if (current == '\\') {
                lexer.input.skip()
                val escaped = lexer.input.peekAt()
                content.append(
                    when (escaped) {
                        'n' -> '\n'
                        't' -> '\t'
                        null -> ' '
                        else -> escaped
                    }
                )
                lexer.input.skip()
            } else {
                content.append(current)
                lexer.input.skip()
            }
            current = lexer.input.peekAt()
        }
        if (current == null) parsingFailure("closing quote")
        lexer.input.skip() // guillemet fermant
        lexer.skipWhitespacesAndComments()
        return content.toString()
    }

    /** A final node is empty but stores the non-coding end of the input (spaces and comments). */
    fun finalNode(): SpaceAndCommentNode = SpaceAndCommentNode(lexer.position, lexer.clearPreviousEmptySpace())
}