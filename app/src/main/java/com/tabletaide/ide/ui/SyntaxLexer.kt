package com.tabletaide.ide.ui

enum class TokenKind { Keyword, Type, Text, Number, Comment, Tag }

data class SyntaxToken(val start: Int, val end: Int, val kind: TokenKind)

/** What the lexer needs to know about a language. Not a parser: good enough to colour code. */
data class SyntaxLanguage(
    val keywords: Set<String> = emptySet(),
    val lineComments: List<String> = emptyList(),
    val blockComment: Pair<String, String>? = null,
    val quotes: String = "\"'",
    val tripleQuotes: Boolean = false,
    val multilineQuotes: String = "",
    val typesByCase: Boolean = true,
    val markup: Boolean = false,
)

object SyntaxLanguages {
    private fun words(s: String) = s.split(' ').toSet()
    private val slash = listOf("//")
    private val cBlock = "/*" to "*/"

    private val kotlin = SyntaxLanguage(
        words(
            "package import class interface object fun val var if else when for while do return true false null as is " +
                "in try catch finally throw private internal open abstract override public protected suspend data " +
                "sealed enum const lateinit init companion by get set this super typealias inline operator infix " +
                "vararg out reified crossinline noinline tailrec annotation value break continue where constructor",
        ),
        slash, cBlock, tripleQuotes = true,
    )
    private val cLike = SyntaxLanguage(
        words(
            "package import class interface enum struct union namespace using template typename public private " +
                "protected static final const constexpr abstract extends implements new delete return if else switch " +
                "case default for while do break continue try catch finally throw throws true false null nullptr this " +
                "super void int long short char float double bool boolean byte unsigned signed auto virtual override " +
                "typedef sizeof extern volatile synchronized instanceof var record sealed foreach in out ref async " +
                "await fn let mut pub impl trait use mod crate match move dyn unsafe where self Self func go defer " +
                "chan map range type select fallthrough guard protocol extension init deinit is as nil inout",
        ),
        slash, cBlock,
    )
    private val script = SyntaxLanguage(
        words(
            "import export from default function class extends const let var return if else switch case for while do " +
                "break continue try catch finally throw new delete typeof instanceof in of true false null undefined " +
                "this super async await yield static get set interface type enum implements private public protected " +
                "readonly declare namespace abstract as is keyof void any string number boolean never unknown",
        ),
        slash, cBlock, multilineQuotes = "`",
    )
    private val python = SyntaxLanguage(
        words(
            "def class return if elif else for while break continue try except finally raise import from as with pass " +
                "lambda yield global nonlocal assert del in is not and or True False None async await match case self",
        ),
        listOf("#"), tripleQuotes = true,
    )
    private val shell = SyntaxLanguage(
        words(
            "if then else elif fi for while until do done case esac in function return exit export local readonly set " +
                "unset shift source echo cd true false def end module require begin rescue ensure unless nil yield",
        ),
        listOf("#"), typesByCase = false,
    )
    private val config = SyntaxLanguage(
        words("true false null yes no on off"), listOf("#", ";"), typesByCase = false,
    )
    private val json = SyntaxLanguage(words("true false null"), slash, cBlock, quotes = "\"", typesByCase = false)
    private val css = SyntaxLanguage(
        words("important inherit initial unset none auto"), emptyList(), cBlock, typesByCase = false,
    )
    private val sql = SyntaxLanguage(
        words(
            "select from where insert into values update set delete create table drop alter add index view join left " +
                "right inner outer on group by order having limit offset union all distinct as and or not null is in " +
                "like between exists primary key foreign references default",
        ).let { it + it.map(String::uppercase) },
        listOf("--"), cBlock, typesByCase = false,
    )
    private val markup = SyntaxLanguage(blockComment = "<!--" to "-->", typesByCase = false, markup = true)

    /** Null means plain text (including Markdown, where code rules would only mislead). */
    fun forPath(path: String?): SyntaxLanguage? {
        val name = path?.substringAfterLast('/')?.lowercase() ?: return null
        return when (name) {
            "dockerfile", "makefile", ".gitignore", ".bashrc", ".zshrc", ".env" -> shell
            else -> when (name.substringAfterLast('.', "")) {
                "kt", "kts", "gradle", "groovy", "scala" -> kotlin
                "java", "c", "h", "cc", "cpp", "hpp", "cs", "go", "rs", "swift", "dart", "php" -> cLike
                "js", "jsx", "mjs", "cjs", "ts", "tsx", "vue", "svelte" -> script
                "py", "pyi" -> python
                "sh", "bash", "zsh", "rb" -> shell
                "yml", "yaml", "toml", "ini", "properties", "conf", "cfg" -> config
                "json", "jsonc" -> json
                "css", "scss", "less" -> css
                "sql" -> sql
                "xml", "html", "htm", "svg" -> markup
                else -> null
            }
        }
    }
}

/** Single pass, always advances, and tolerates unterminated strings and comments. */
fun tokenize(text: String, language: SyntaxLanguage): List<SyntaxToken> {
    val out = ArrayList<SyntaxToken>()
    val n = text.length
    var i = 0

    fun lineEnd(from: Int): Int = text.indexOf('\n', from).let { if (it < 0) n else it }
    fun after(marker: String, from: Int): Int =
        text.indexOf(marker, from).let { if (it < 0) n else it + marker.length }

    fun stringEnd(start: Int): Int {
        val quote = text[start]
        if (language.tripleQuotes && text.startsWith("$quote$quote$quote", start)) {
            return after("$quote$quote$quote", start + 3)
        }
        val multiline = quote in language.multilineQuotes
        var j = start + 1
        while (j < n) {
            when {
                text[j] == '\\' -> j++
                text[j] == quote -> return j + 1
                text[j] == '\n' && !multiline -> return j
            }
            j++
        }
        return n
    }

    while (i < n) {
        val c = text[i]
        val block = language.blockComment
        when {
            block != null && text.startsWith(block.first, i) -> {
                val end = after(block.second, i + block.first.length)
                out += SyntaxToken(i, end, TokenKind.Comment)
                i = end
            }
            language.lineComments.any { text.startsWith(it, i) } &&
                // In # languages, "a#b" is not a comment.
                (c == '/' || c == '-' || i == 0 || text[i - 1].isWhitespace()) -> {
                val end = lineEnd(i)
                out += SyntaxToken(i, end, TokenKind.Comment)
                i = end
            }
            language.markup && c == '<' -> {
                var j = i + 1
                while (j < n && (text[j].isLetterOrDigit() || text[j] in "/!?-:_.")) j++
                out += SyntaxToken(i, j, TokenKind.Tag)
                i = j
                // Attribute values, up to the end of the tag.
                while (i < n && text[i] != '>') {
                    if (text[i] == '"' || text[i] == '\'') {
                        val end = text.indexOf(text[i], i + 1).let { if (it < 0) n else it + 1 }
                        out += SyntaxToken(i, end, TokenKind.Text)
                        i = end
                    } else {
                        i++
                    }
                }
                if (i < n) out += SyntaxToken(i, ++i, TokenKind.Tag)
            }
            language.markup -> i++
            c in language.quotes || c in language.multilineQuotes -> {
                val end = stringEnd(i)
                out += SyntaxToken(i, end, TokenKind.Text)
                i = end.coerceAtLeast(i + 1)
            }
            c.isDigit() -> {
                var j = i + 1
                while (j < n && (text[j].isLetterOrDigit() || text[j] == '_' ||
                        (text[j] == '.' && j + 1 < n && text[j + 1].isDigit()))
                ) {
                    j++
                }
                out += SyntaxToken(i, j, TokenKind.Number)
                i = j
            }
            c.isLetter() || c == '_' -> {
                var j = i + 1
                while (j < n && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                val word = text.substring(i, j)
                when {
                    word in language.keywords -> out += SyntaxToken(i, j, TokenKind.Keyword)
                    language.typesByCase && c.isUpperCase() && word.length > 1 ->
                        out += SyntaxToken(i, j, TokenKind.Type)
                }
                i = j
            }
            else -> i++
        }
    }
    return out
}
