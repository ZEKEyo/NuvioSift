package com.nuvio.sift.core

/**
 * Which country a Live TV channel is from, for the guide's Country filter.
 *
 * Playlists have no country field, so this reads the labels providers use, strongest first:
 *  1. a tag in the channel's name ("US: ESPN", "|UK| Sky One", "ESPN (US)", "Sky One | UK HD")
 *  2. a tag or a country's name in its group ("US| SPORTS", "France - Cinema", "Canadian Channels")
 *  3. the country at the end of its guide id ("ESPN.us", "BBCOne.uk", "KABC.us_locals1")
 * A channel none of these place has no country; it is never guessed from what it's called.
 */
object SiftCountries {
    /** The filter's choice for channels that don't say where they're from. */
    const val UNKNOWN = "unknown"

    private class Country(val code: String, val name: String, val tags: List<String>, val words: List<String>)

    // code | name | extra tags | other names (without accents, lower case).
    // Languages that aren't one country ("Spanish", "Arabic", "English") are left out on purpose.
    private val table = """
US|United States|USA|united states of america,estados unidos,etats unis
GB|United Kingdom|UK,GBR,ENG|great britain,britain,british,england,scotland,wales,northern ireland
CA|Canada|CAN|canadian
AU|Australia|AUS|australian
NZ|New Zealand|NZL|
IE|Ireland|IRL|irish
FR|France|FRA|french,francais,francaise
DE|Germany|GER,DEU|german,deutschland,deutsch
AT|Austria|AUT|austrian,osterreich
CH|Switzerland|SUI,CHE|swiss,schweiz,suisse
NL|Netherlands|NED,NLD|holland,dutch,nederland,nederlands
BE|Belgium|BEL|belgian,belgie,belgique
LU|Luxembourg|LUX|
ES|Spain|ESP|espana
PT|Portugal|POR,PRT|
IT|Italy|ITA|italian,italia,italiano
GR|Greece|GRE,GRC|greek,hellas
CY|Cyprus|CYP|
MT|Malta|MLT|maltese
SE|Sweden|SWE|swedish,sverige
NO|Norway|NOR|norwegian,norge
DK|Denmark|DEN,DNK|danish,danmark
FI|Finland|FIN|finnish,suomi
IS|Iceland|ISL|icelandic
PL|Poland|POL|polish,polska,polskie
CZ|Czechia|CZE|czech republic,czech
SK|Slovakia|SVK|slovak
HU|Hungary|HUN|hungarian,magyar
RO|Romania|ROU,ROM|romanian
BG|Bulgaria|BGR,BUL|bulgarian
RS|Serbia|SRB|serbian,srbija
HR|Croatia|HRV,CRO|croatian,hrvatska
BA|Bosnia and Herzegovina|BIH,BOS|bosnia,bosnian,bosna
SI|Slovenia|SVN,SLO|slovenian
MK|North Macedonia|MKD|macedonia,macedonian
ME|Montenegro|MNE|
AL|Albania|ALB|albanian,shqip
XK|Kosovo|KOS,XKX|
UA|Ukraine|UKR|ukrainian
RU|Russia|RUS|russian
BY|Belarus|BLR|belarusian
MD|Moldova|MDA|
LT|Lithuania|LTU|lithuanian
LV|Latvia|LVA|latvian
EE|Estonia|EST|estonian
TR|Turkey|TUR,TURK|turkiye,turkish
GE|Georgia (country)|GEO|
AM|Armenia|ARM|armenian
AZ|Azerbaijan|AZE|
KZ|Kazakhstan|KAZ|
UZ|Uzbekistan|UZB|
IL|Israel|ISR|israeli
IR|Iran|IRN|iranian,persian
IQ|Iraq|IRQ|iraqi
SY|Syria|SYR|syrian
LB|Lebanon|LBN|lebanese
JO|Jordan|JOR|
PS|Palestine|PSE|palestinian
SA|Saudi Arabia|KSA,SAU|saudi
AE|United Arab Emirates|UAE,ARE|emirates
QA|Qatar|QAT|
KW|Kuwait|KWT,KUW|
BH|Bahrain|BHR|
OM|Oman|OMN|
YE|Yemen|YEM|
EG|Egypt|EGY|egyptian
LY|Libya|LBY|
TN|Tunisia|TUN|tunisian,tunisie
DZ|Algeria|DZA,ALG|algerian,algerie
MA|Morocco|MAR|moroccan,maroc
SD|Sudan|SDN|
SO|Somalia|SOM|somali
ET|Ethiopia|ETH|ethiopian
ER|Eritrea|ERI|
KE|Kenya|KEN|kenyan
NG|Nigeria|NGA|nigerian
GH|Ghana|GHA|
SN|Senegal|SEN|
CI|Ivory Coast|CIV|cote d ivoire
CM|Cameroon|CMR|cameroun
CD|DR Congo|COD|congo
ZA|South Africa|ZAF,RSA|south african
IN|India|IND|indian
PK|Pakistan|PAK|pakistani
BD|Bangladesh|BGD,BAN|bangla,bangladeshi
LK|Sri Lanka|LKA|
NP|Nepal|NPL|nepali
AF|Afghanistan|AFG|afghan
CN|China|CHN|chinese
TW|Taiwan|TWN|
HK|Hong Kong|HKG|
JP|Japan|JPN|japanese
KR|South Korea|KOR|korea,korean
TH|Thailand|THA|thai
VN|Vietnam|VNM,VIE|vietnamese
PH|Philippines|PHL,PHI|filipino,pinoy
ID|Indonesia|IDN|indonesian
MY|Malaysia|MYS,MAS|malaysian
SG|Singapore|SGP|
KH|Cambodia|KHM|khmer
MX|Mexico|MEX|mexican
BR|Brazil|BRA|brasil,brazilian
AR|Argentina|ARG|argentinian
CL|Chile|CHL,CHI|chilean
CO|Colombia|COL|colombian
PE|Peru|PER|peruvian
VE|Venezuela|VEN|
EC|Ecuador|ECU|
UY|Uruguay|URY,URU|
PY|Paraguay|PRY,PAR|
BO|Bolivia|BOL|
CR|Costa Rica|CRI,CRC|
PA|Panama|PAN|
GT|Guatemala|GTM|
HN|Honduras|HND,HON|
SV|El Salvador|SLV|
NI|Nicaragua|NIC|
DO|Dominican Republic|DOM|dominican,republica dominicana
CU|Cuba|CUB|cuban
PR|Puerto Rico|PRI|
HT|Haiti|HTI|haitian
JM|Jamaica|JAM|jamaican
TT|Trinidad and Tobago|TTO|trinidad
SR|Suriname|SUR|
""".trim().lines().map { row ->
        val (code, name, tags, words) = row.split('|')
        Country(code, name, tags.list(), words.list())
    }

    private fun String.list() = if (isEmpty()) emptyList() else split(',')

    /** Two-letter tags playlists use for a language or as a word ("AR" is Arabic, "AF" is Africa). */
    private val notTags = setOf("AR", "AF", "AM", "SO", "DO", "SD", "PR", "PA", "OM", "ME", "ID", "MY", "IS", "TT", "SV", "SR", "ET", "CD", "EC", "NI")

    /** Three-letter tags that are more often a word or a channel's own letters. */
    private val notLongTags = setOf("MAR", "PAN", "PAR", "BAN", "VEN", "SEN", "MAS", "PHI", "CHI", "EST", "SUR", "ARM", "NIC", "JAM", "KEN", "HON", "PER", "BOS", "DEN", "ARE", "CAN", "FIN", "POR", "CUB", "SOM", "ROM", "KOS", "ALG", "BUL", "IND")

    /** Real tags that are also everyday words: they need a separator or brackets in front of a name. */
    private val wordTags = setOf("IN", "IT", "NO", "AT", "BE", "AL", "SI", "MA", "DE", "ES", "CO", "PE", "LA", "CH", "SA")

    /** Tags clear enough to count with only a space after or before them ("US ESPN", "ESPN UK HD"). */
    private val spacedTags = setOf("US", "USA", "UK")

    private val byCode = table.associateBy { it.code }
    private val byTag: Map<String, String> = buildMap {
        for (c in table) {
            if (c.code !in notTags) put(c.code, c.code)
            c.tags.forEach { if (it !in notLongTags) put(it, c.code) }
        }
    }
    /** "[CAN] TSN" is Canada. The other long tags stay out in brackets too: "(BOS)" and "(IND)" are teams. */
    private val byBoxedTag: Map<String, String> = byTag + ("CAN" to "CA")
    private val byName: Map<String, String> by lazy { buildMap {
        for (c in table) {
            put(fold(c.name.substringBefore(" (")).takeIf { it != "georgia" } ?: "republic of georgia", c.code)
            c.words.forEach { put(it, c.code) }
        }
    } }
    private val longestName by lazy { byName.keys.maxOf { it.count { ch -> ch == ' ' } } + 1 }

    private val quality = setOf("HD", "FHD", "UHD", "SD", "4K", "8K", "HEVC", "RAW", "H265", "H264", "HDR", "50FPS", "60FPS", "FPS", "LQ", "HQ", "VIP", "BACKUP")

    /** Every country this knows, by code. */
    val codes: Set<String> get() = byCode.keys

    fun name(code: String): String = byCode[code]?.name ?: code

    /** The country [code] for a channel, or null when nothing says. */
    fun detect(name: String, group: String, guideId: String?): String? =
        inName(name) ?: inGroup(group) ?: inGuideId(guideId)

    /** Countries for a whole channel list, keyed by [key]. A list has few groups, so each is read once. */
    fun <T> detectAll(channels: List<T>, key: (T) -> String, name: (T) -> String, group: (T) -> String, guideId: (T) -> String?): Map<String, String> {
        val groups = HashMap<String, String?>()
        val out = HashMap<String, String>(channels.size)
        for (c in channels) {
            val g = group(c)
            val code = inName(name(c)) ?: groups.getOrPut(g) { inGroup(g).orEmpty() }?.ifEmpty { null } ?: inGuideId(guideId(c))
            if (code != null) out[key(c)] = code
        }
        return out
    }

    /** Whether a channel from [country] passes the filter set to [choice] ("" is every country). */
    fun matches(choice: String, country: String?): Boolean = when (choice) {
        "" -> true
        UNKNOWN -> country == null
        else -> country == choice
    }

    /** What the picker offers: each country with its channel count, most channels first, unknown last. */
    fun choices(countries: Map<String, String>, total: Int): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        countries.values.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        val known = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { name(it.key) }).map { it.key to it.value }
        val unknown = total - countries.size
        return if (unknown > 0) known + (UNKNOWN to unknown) else known
    }

    internal fun isTag(text: String): Boolean = text in byTag

    internal fun inName(name: String): String? {
        if (name.length < 3) return null
        val parts = segments(name)
        if (parts.size > 1) {
            parts.first().let { label(it, first = true)?.let { code -> return code } }
            for (i in parts.lastIndex downTo 1) label(parts[i], first = false)?.let { return it }
        }
        val words = parts.lastOrNull()?.text?.split(' ')?.filter { it.isNotEmpty() }.orEmpty()
        val front = parts.firstOrNull()?.text?.substringBefore(' ')
        if (front in spacedTags && (parts.size > 1 || words.size > 1)) return byTag[front]
        val end = words.indexOfLast { it.uppercase() !in quality }
        return if (end > 0) words[end].takeIf { it in spacedTags }?.let { byTag[it] } else null
    }

    internal fun inGroup(group: String): String? {
        if (group.length < 2) return null
        val parts = segments(group)
        parts.forEachIndexed { i, part -> label(part, first = i == 0 || parts.size == 1)?.let { return it } }
        // "USA SPORTS", "CA NEWS": the tag as the first word.
        for (part in parts) part.text.substringBefore(' ').takeIf { it !in wordTags }?.let { byTag[it] }?.let { return it }
        // "ENTERTAINMENT UK HD": the clear tags count anywhere.
        for (part in parts) part.text.split(' ').firstOrNull { it in spacedTags }?.let { return byTag[it] }
        val words = fold(group).split(' ')
        for (size in minOf(longestName, words.size) downTo 1) {
            for (i in 0..words.size - size) byName[words.subList(i, i + size).joinToString(" ")]?.let { return it }
        }
        return null
    }

    internal fun inGuideId(id: String?): String? {
        val dot = id?.lastIndexOf('.')?.takeIf { it > 0 } ?: return null
        val end = id.substring(dot + 1).takeWhile { it in 'a'..'z' || it in 'A'..'Z' }.uppercase()
        // What follows may only be a number or a note: ".us2", ".us@East", ".us_locals1".
        if (id.getOrNull(dot + 1 + end.length)?.let { it.isLetter() } == true) return null
        return when {
            end == "UK" -> "GB"
            end.length == 2 -> end.takeIf { it in byCode }
            else -> null
        }
    }

    private class Segment(val text: String, val boxed: Boolean)

    private fun label(part: Segment, first: Boolean): String? {
        // "ESPN | US FHD": the quality after a tag isn't part of it.
        val text = part.text.split(' ').dropLastWhile { it.uppercase() in quality }.joinToString(" ")
        if (text.length < 2) return null
        if (text.length <= 4 && text.all { it in 'A'..'Z' }) {
            (if (part.boxed) byBoxedTag else byTag)[text]?.let { if (first || part.boxed || text !in wordTags) return it }
        }
        return if (text.length >= 4 && text.length <= 32) byName[fold(text)] else null
    }

    /** [text] cut at brackets, bars, colons, symbols and spaced dashes; a hyphen inside a word stays. */
    private fun segments(text: String): List<Segment> {
        val out = ArrayList<Segment>(4)
        val cur = StringBuilder()
        var open = false
        fun close(boxedEnd: Boolean) {
            val s = cur.trim().toString()
            if (s.isNotEmpty()) out += Segment(s, open && boxedEnd)
            cur.clear()
        }
        for (i in text.indices) {
            val ch = text[i]
            val dash = ch == '-' || ch == '–' || ch == '—'
            when {
                ch.isLetterOrDigit() || ch == ' ' || ch in "&'+.,/!" -> cur.append(ch)
                dash && !(text.getOrNull(i - 1)?.isWhitespace() == true || text.getOrNull(i + 1)?.isWhitespace() == true) -> cur.append(ch)
                else -> { close(!dash && ch != ':'); open = !dash && ch != ':' }
            }
        }
        close(false)
        return out
    }

    private fun fold(value: String): String {
        val out = StringBuilder(value.length)
        for (ch in value.lowercase()) {
            val plain = accents[ch] ?: ch
            if (plain.isLetterOrDigit()) out.append(plain) else if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
        }
        return out.trimEnd().toString()
    }

    private val accents: Map<Char, Char> by lazy {
        buildMap {
            fun add(plain: Char, marked: String) = marked.forEach { put(it, plain) }
            add('a', "àáâãäåāă"); add('c', "çćč"); add('e', "èéêëēė"); add('i', "ìíîïīı"); add('n', "ñńň")
            add('o', "òóôõöøō"); add('s', "śšş"); add('u', "ùúûüū"); add('z', "žźż"); add('g', "ğ")
        }
    }
}
