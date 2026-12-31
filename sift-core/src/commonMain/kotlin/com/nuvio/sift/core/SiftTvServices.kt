package com.nuvio.sift.core

/**
 * Rebuilds a TV service's guide (DIRECTV, DISH, YouTube TV…) out of your own Live TV channels.
 *
 * [table] says which channels each plan carries, and the channel numbers DIRECTV and DISH use.
 * [match] finds the best feed for each one in your playlists. Streaming services have no channel
 * numbers, so theirs are grouped by kind: locals, sports, news, entertainment, family, movies, Spanish.
 *
 * Lineups come from public channel lists read in December 2026. Services change them, and regional
 * sports networks are left out because they depend on where you live. The Sling Orange and Blue
 * split is the least certain part.
 */
object SiftTvServices {
    class Plan(val id: String, val name: String)
    class Service(val id: String, val name: String, val plans: List<Plan>)

    /** A channel of a plan. [number] is the service's own, null when it has none or it depends on the city. */
    class Spot(val name: String, val number: Int?)

    /** A channel from your playlists. */
    class Feed(val key: String, val name: String, val group: String, val guideId: String?, val favorite: Boolean)

    class Match(val spot: Spot, val key: String)

    class Result(val matched: List<Match>, val missing: List<Spot>) {
        val total: Int get() = matched.size + missing.size
    }

    val services: List<Service> = listOf(
        Service("directv", "DIRECTV", listOf(Plan("1", "Entertainment"), Plan("2", "Choice"), Plan("3", "Ultimate"), Plan("4", "Premier"))),
        Service("dish", "DISH", listOf(Plan("1", "America's Top 120"), Plan("2", "America's Top 200"), Plan("3", "America's Top 250"))),
        Service("youtubetv", "YouTube TV", listOf(
            Plan("y", "Main plan"), Plan("S", "Sports"), Plan("E", "Entertainment"), Plan("SN", "Sports + News"),
            Plan("SE", "Sports + Entertainment"), Plan("NE", "News + Entertainment"), Plan("NF", "News + Family"), Plan("EF", "Entertainment + Family"),
            Plan("SF", "Sports + Family"), Plan("SNE", "Sports + News + Entertainment"), Plan("SNF", "Sports + News + Family"),
            Plan("SEF", "Sports + Entertainment + Family"), Plan("NEF", "News + Entertainment + Family"),
        )),
        Service("hulu", "Hulu + Live TV", listOf(Plan("h", "Live TV"))),
        Service("sling", "Sling TV", listOf(Plan("ob", "Orange + Blue"), Plan("o", "Orange"), Plan("b", "Blue"))),
        Service("fubo", "Fubo", listOf(Plan("f", "Fubo"))),
        Service("philo", "Philo", listOf(Plan("p", "Philo"))),
    )

    fun service(id: String): Service? = services.firstOrNull { it.id == id }

    /** "DIRECTV Choice"; just the service's name when it has one plan. */
    fun title(service: Service, plan: Plan): String =
        if (service.plans.size == 1) service.name else service.name + " " + plan.name

    private class Channel(
        val name: String, val kind: Char, val directv: Pair<Int, Int>?, val dish: Pair<Int, Int>?, val flags: String, val aliases: List<String>,
    )

    // name | kind | DIRECTV number:lowest plan | DISH number:lowest plan | other services | other names
    // Kinds: L local, S sports, N news, E entertainment, F family, M movies, X Spanish, O other.
    // Plans count up from the smallest (DIRECTV 1-4, DISH 1-3); a bigger plan has all of a smaller one's.
    // Other services: y YouTube TV (S, N, E and F are its genre plans), h Hulu, f Fubo, p Philo,
    // o Sling Orange, b Sling Blue.
    private val table: List<Channel> = """
ABC|L|0:1|0:1|yhfb|
CBS|L|0:1|0:1|yhf|
NBC|L|0:1|0:1|yhfb|
FOX|L|0:1|0:1|yhfb|
The CW|L|0:1|0:1|yhf|cw,cw network
PBS|L|0:1|0:1|yh|
Telemundo|L|0:1|835:2|yh|
Univision|L|402:1|827:2|yf|
UniMás|L|408:2|830:2|yf|
ESPN|S|206:1|140:1|yShfo|
ESPN2|S|209:1|143:1|yShfo|espn 2
ESPNews|S|207:2|142:1|yShf|espn news
ESPNU|S|208:2|141:1|yShf|espn u
SEC Network|S|611:2|404:2|yShf|sec,secn
ACC Network|S|612:2|402:2|yShf|acc,accn
Big Ten Network|S|610:2|405:2|yShf|btn,big 10 network,b1g network
FS1|S|219:1|150:1|yShfb|fox sports 1,fox sports one
FS2|S|618:3|149:2|yShf|fox sports 2,fox sports two
CBS Sports Network|S|221:3|158:2|yShf|cbssn,cbs sports
NBC Sports Network|S|||yS|nbcsn,nbc sports
NFL Network|S|212:2|154:2|yShfb|nfl,nfln
NFL RedZone|S|211:4||f|redzone,nfl red zone,red zone
NBA TV|S|216:2|156:2|ySf|nba
MLB Network|S|213:2|152:2|hf|mlb,mlbn
NHL Network|S|215:3|157:2|f|nhl,nhln
Golf Channel|S|218:2|401:2|yShb|golf
Tennis Channel|S|217:2|400:2||tennis,tennis tv
Outdoor Channel|S|606:3|396:2|f|outdoor
Sportsman Channel|S|605:3|395:3|f|sportsman
Pursuit Channel|S|604:1|393:1||pursuit
World Fishing Network|S||||wfn
MAVTV|S|214:1|||mav tv
Willow|S|625:4||f|willow tv,willow cricket,willow by cricbuzz
TVG|S|602:2|398:1|h|fanduel tv,tvg network
beIN Sports|S||392:3|f|bein sports usa,bein
Cowboy Channel|S|603:3|232:1||the cowboy channel
CNN|N|202:1|200:1|yNhob|
CNN International|N|358:1||h|cnni,cnn intl
HLN|N|204:1|202:1|yE|headline news
Fox News|N|360:1|205:1|yNhfb|fox news channel,fnc
Fox Business|N|359:1|206:1|yNhf|fox business network,fbn
MS NOW|N|356:1|209:1|yNhb|msnbc,msnow
CNBC|N|355:1|208:1|yNh|
CNBC World|N|357:2|||
NewsNation|N|307:1|239:1|yNh|news nation,wgn america,wgn
Newsmax|N|349:1|216:1|yNhf|newsmax tv,newsmax 1
Bloomberg|N|353:4|203:3|yNhfob|bloomberg television,bloomberg tv
BBC News|N|346:3||yp|bbc world news
ABC News Live|N|||yN|abc news
NBC News NOW|N|||yNh|nbc news
Fox Weather|N||222:1|yN|
LiveNOW from FOX|N|||yN|livenow,live now fox,livenow fox
C-SPAN|N|350:1|210:1|yN|cspan 1
C-SPAN 2|N|351:1|211:1|yN|cspan2
Weather Channel|N|362:2|214:1|yhf|weather
AccuWeather|N|361:1||fp|
WeatherNation|N||215:1||weather nation
Cheddar News|N|354:2||yhfpob|cheddar
i24 News|N|343:3|||i24
Free Speech TV|N|348:1|9415:1||fstv
The First|N|347:1|||first tv
A&E|E|265:2|118:1|hpob|a and e,ae network,aande network,arts and entertainment
AMC|E|254:1|131:1|ypob|
AXS TV|E|340:1|167:1|fpob|axs
BBC America|E|264:1|135:2|ypob|bbca
BET|E|329:1|124:2|yEhfpob|black entertainment television
BET Her|E|330:3|251:3|yfp|
Bravo|E|237:1|129:1|yEhb|bravo tv
CLEO TV|E|341:1||fp|cleo
CMT|E|327:1|166:1|yEhfp|country music television
Comedy Central|E|249:1|107:1|yEhfpob|
Comedy.TV|E|382:2||yh|
Cooking Channel|E|232:2|113:2|p|cooking
COZI TV|E|80:2|253:1|yh|cozi
Crime + Investigation|E||||crime and investigation,ci network,ci
Destination America|E|286:3|194:3|p|
Discovery Channel|E|278:1|182:1|yEhpb|discovery
Discovery Life|E|261:3||hp|
E!|E|236:1|114:1|yEhb|e entertainment,e entertainment television
Food Network|E|231:1|110:1|yEhpob|food
Freeform|E|311:1|180:1|yEhfo|abc family
Fuse|E|339:2|164:1|fob|fuse tv
FX|E|248:1|136:1|yEhfb|
FXX|E|259:1|125:1|yEhf|
FYI|E|266:3|119:2|hpob|
Game Show Network|E|233:2|116:2|yEhfp|gsn
getTV|E|83:2|373:1|yhfp|get,great entertainment television
Great American Family|E|326:2|165:3|yhfp|gac family,gac,great american country
Grio|E|342:1||h|the grio
Hallmark Channel|E|312:1|185:2|yEhfp|hallmark
Hallmark Mystery|E|565:1|187:2|yEhfp|hallmark movies and mysteries,hallmark movies mysteries,hallmark mysteries
Hallmark Family|E||186:2|yE|hallmark drama
Heroes & Icons|E|385:2|293:1||heroes and icons,h and i,hi
HGTV|E|229:1|112:1|yEhpob|home and garden television
History|E|269:2|120:1|hpob|history channel
IFC|E|333:1|133:1|ypob|independent film channel
INSP|E|364:1|259:1||inspiration network
Investigation Discovery|E|285:1|192:1|yEhpob|id,id channel,investigation discovery id
ION|E|305:1|250:1|yf|ion television,ion tv
Justice Central|E|383:2|240:1|yh|justice central tv
Law & Crime|E||252:1|yfp|law and crime,law and crime network
Lifetime|E|252:2|108:1|hpob|lifetime tv,lifetime network
Logo|E|272:3|254:3|fp|logo tv
Magnolia Network|E|230:3|111:1|yEhp|magnolia,diy network,diy
MeTV|E||||me tv,memorable entertainment television
MotorTrend|E|281:1|246:1|yhpo|motor trend,velocity
MTV|E|331:1|160:1|yEhfp|
MTV2|E|332:1|161:1|yfp|mtv 2
MTV Classic|E|336:3|163:3|yfp|vh1 classic
MTV Live|E||369:1|fp|mtv live hd
Ovation|E|274:1|||ovation tv
OWN|E|279:2|189:2|yEhp|oprah winfrey network,oprah
Oxygen|E|251:3|127:2|yEh|oxygen true crime
Paramount Network|E|241:1|241:1|yEhfp|spike,spike tv,paramount
Pop|E|273:2|117:1|yEhfp|pop tv
Reelz|E|238:1|299:1|p|reelz channel,reelzchannel
Revolt|E|384:1||fp|revolt tv
RFD-TV|E|345:1|231:2||rfd
Science Channel|E|284:2|193:2|p|science
Start TV|E||291:1|yhp|start
SundanceTV|E|239:1|126:2|yp|sundance
Syfy|E|244:1|122:1|yEhb|sci fi
Tastemade|E|235:2||yfp|
TBS|E|247:1|139:1|ySEhob|
TLC|E|280:1|183:1|yEhpb|the learning channel
TNT|E|245:1|138:1|ySEhob|
Travel Channel|E|277:2|196:1|yEhpob|travel
truTV|E|246:1|242:1|ySEhb|tru
TV Land|E|304:1|106:1|yEhfp|
TV One|E|328:1||p|tvone
UPtv|E|338:2|188:2|p|up
USA Network|E|242:1|105:1|ySEhb|usa
VH1|E|335:1|162:1|yEhfp|vh 1
VICE|E|271:2|121:2|hpob|vice tv,viceland
WE tv|E|260:1|128:1|yp|we,womens entertainment
Smithsonian Channel|E|570:3|367:3|yFhfp|smithsonian
American Heroes Channel|E|287:3|195:3|hp|ahc,american heroes,military channel
Animal Planet|F|282:1|184:1|yEhp|
National Geographic|F|276:1|197:1|yFhfb|nat geo,natgeo,national geographic channel,nat geo channel
Nat Geo Wild|F|283:2|190:1|yFhf|natgeo wild,national geographic wild,nat geo wild channel
Disney Channel|F|290:1|172:1|yFhfo|disney
Disney Junior|F|289:1|168:2|yFhf|disney jr
Disney XD|F|292:1|174:2|yFhf|
Cartoon Network|F|296:1|176:1|yFEhob|cartoon,adult swim,cartoon network adult swim
Boomerang|F|298:1|175:2||
Discovery Family|F|294:3|179:2|p|
Nickelodeon|F|299:1|170:1|yFhfp|nick,nickelodeon nick at nite,nick at nite
Nick Jr.|F|301:2|169:3|yFhfpob|nick junior,nickjr
Nicktoons|F|302:2|178:3|yfp|nick toons
TeenNick|F|303:1|181:2|yfp|teen nick
PBS Kids|F|288:1||yFh|
Universal Kids|F|295:3||h|sprout
BabyFirst|F|293:1|823:1||baby first,baby first tv
BabyTV|F|425:1||f|
BYUtv|F|374:1|9403:1||byu
TCM|M|256:1|132:2|yEh|turner classic movies
FXM|M|258:3|384:3|yEhf|fx movie,fx movie channel,fox movie channel
Lifetime Movies|M|253:2|109:2|hp|lmn,lifetime movie network,lifetime movie
Family Movie Classics|M|314:1|387:1||fmc,family movie channel
FETV|M|323:1|82:1||family entertainment television
ShortsTV|M|573:2|||shorts,shorts hd
MoviePlex|M||377:3||
HBO|M|501:4|||hbo 1
HBO 2|M|502:4|||hbo2,hbo hits
HBO Drama|M|503:4|||hbo signature
HBO Comedy|M|506:4|||
HBO Family|M|507:4|||
HBO Movies|M|509:4|||hbo zone
Cinemax|M|515:4|||max cinemax
MoreMax|M|517:4|||more max,cinemax hits
ActionMax|M|519:4|||action max,cinemax action
ThrillerMax|M|522:4|||thriller max,cinemax thrillermax
Starz|M|525:4|||
Starz Kids & Family|M|527:4|||starz kids and family,starz kids family,starz kids
Starz Comedy|M|528:4|||
Starz Edge|M|529:4|||
Starz in Black|M|530:4|||
Starz Cinema|M|531:4|||
Starz Encore|M|535:3|||encore
Starz Encore Classic|M|537:3|346:3||encore classic
Starz Encore Westerns|M|538:3|342:3||encore westerns,encore western,starz encore western
Starz Encore Suspense|M|539:3|344:3||encore suspense
Starz Encore Black|M|540:3|345:3||encore black
Starz Encore Action|M|541:3|343:3||encore action
Starz Encore Family|M|542:3|347:3||encore family
Showtime|M|545:4|||paramount plus with showtime,paramount with showtime,sho
Showtime 2|M|547:4|||sho2,showtime2
Showtime x BET|M|548:4|||shoxbet,sho x bet,showtime bet
Showtime Extreme|M|549:4|||sho extreme
Showtime Showcase|M|550:4|||sho showcase
Showtime Next|M|551:4|||sho next
Showtime FamilyZone|M|552:4|||showtime family zone,showtime family
The Movie Channel|M|553:3|329:3||tmc
The Movie Channel Xtra|M|555:4|328:3||tmc xtra,movie channel extra,tmc extra
Flix|M|556:4|||
Galavisión|X|404:1|273:2|yEf|galavision
Universo|X|410:3|838:3|yh|nbc universo
TUDN|X|464:3|856:2|yhf|univision deportes
CNN en Español|X|419:1|||
ESPN Deportes|X||||
Fox Deportes|X|||f|
Estrella TV|X||852:2||estrella
beIN Sports en Español|X||860:3|f|bein espanol,bein sports espanol
HITN|X|461:1|880:1||
Bandamax|X|433:1|||
QVC|O|317:1|71:1|yEhob|
QVC2|O|315:1|255:1||qvc 2
HSN|O|240:1|87:1|yE|home shopping network
HSN2|O|310:1|226:1||hsn 2
Shop LC|O|226:1|||
TBN|O|372:1|260:1||trinity broadcasting network
Daystar|O|369:1|263:1||
EWTN|O|370:1|261:2||
SonLife|O|344:1|257:1||sonlife broadcasting,sonlife broadcasting network,sbn
NASA TV|O|352:1|286:1||nasa
""".trim().lines().map { row ->
        val cells = row.split('|')
        fun tier(text: String) = if (text.isEmpty()) null else text.substringBefore(':').toInt() to text.substringAfter(':').toInt()
        Channel(cells[0], cells[1][0], tier(cells[2]), tier(cells[3]), cells[4], cells[5].split(',').filter { it.isNotEmpty() })
    }

    private const val KINDS = "LSNEFMXO"
    private val byAlias: Map<String, Channel> by lazy { buildMap {
        for (c in table) {
            put(squash(words(c.name)), c)
            c.aliases.forEach { put(squash(words(it)), c) }
        }
    } }

    /** The plan's channels in its guide order: by number where the service has them, else by kind. */
    fun lineup(service: Service, plan: Plan): List<Spot> = channels(service, plan).map { it.second }

    private fun channels(service: Service, plan: Plan): List<Pair<Channel, Spot>> {
        fun tiered(place: (Channel) -> Pair<Int, Int>?) = table.mapNotNull { c ->
            val (number, lowest) = place(c) ?: return@mapNotNull null
            if (lowest > plan.id.toInt()) null else c to Spot(c.name, number.takeIf { it > 0 })
        }.sortedBy { (_, spot) -> spot.number ?: 0 }
        return when (service.id) {
            "directv" -> tiered(Channel::directv)
            "dish" -> tiered(Channel::dish)
            else -> table.filter { c -> c.flags.any { it in plan.id } || (c.kind == 'L' && service.id == "youtubetv" && 'y' in c.flags) }
                .sortedBy { KINDS.indexOf(it.kind) }.map { it to Spot(it.name, null) }
        }
    }

    /** Finds the best of [feeds] for every channel of the plan. */
    fun match(service: Service, plan: Plan, feeds: List<Feed>): Result {
        val best = HashMap<Channel, Pair<Feed, Int>>()
        val groupCountries = HashMap<String, String>()
        for (feed in feeds) {
            if (skipped.containsMatchIn(feed.group) || skipped.containsMatchIn(feed.name)) continue
            val local = local(feed)
            val channel = local?.first ?: find(feed.name) ?: continue
            val country = SiftCountries.inName(feed.name)
                ?: groupCountries.getOrPut(feed.group) { SiftCountries.inGroup(feed.group).orEmpty() }.ifEmpty { null }
                ?: SiftCountries.inGuideId(feed.guideId)
            if (country != null && country != "US") continue
            val score = (if (feed.favorite) 1000 else 0) + (if (country == "US") 200 else 0) + (local?.second ?: 0) +
                (if (feed.guideId.isNullOrBlank()) 0 else 50) + quality(feed.name)
            val held = best[channel]
            if (held == null || score > held.second) best[channel] = feed to score
        }
        val matched = ArrayList<Match>()
        val missing = ArrayList<Spot>()
        for ((channel, spot) in channels(service, plan)) {
            val feed = best[channel]?.first
            if (feed == null) missing += spot else matched += Match(spot, feed.key)
        }
        return Result(matched, missing)
    }

    // Loops, pay-per-view, spare copies and radio are never the channel itself.
    private val skipped = Regex("""\b(24/7|24-7|PPV|VOD|RADIO|REPLAY|BACKUP|BKP|LOOP|MUSIC CHOICE|XXX|ADULTS?)\b""", RegexOption.IGNORE_CASE)

    private val noise = setOf("hd", "fhd", "uhd", "sd", "4k", "8k", "hdr", "hevc", "h264", "h265", "raw", "50fps", "60fps", "fps", "lq", "hq", "vip",
        "1080p", "1080i", "720p", "2160p", "east", "us", "usa", "en", "eng", "english", "feed", "live tv")

    /** The table's channel for a playlist name, or null. "West" feeds are a different channel. */
    internal fun matchName(name: String): String? = find(name)?.name

    private fun find(name: String): Channel? {
        val all = words(name)
        if ("west" in all || "pacific" in all) return null
        byAlias[squash(all)]?.let { return it }
        // Tags only come off the ends, so "USA Network" and "BBC America" keep their names.
        var left = all
        while (left.size > 1 && left.last() in noise) { left = left.dropLast(1); byAlias[squash(left)]?.let { return it } }
        while (left.size > 1 && left.first() in noise) { left = left.drop(1); byAlias[squash(left)]?.let { return it } }
        for (end in listOf("channel", "network", "tv")) if (left.size > 1 && left.last() == end) byAlias[squash(left.dropLast(1))]?.let { return it }
        return null
    }

    private val networks = mapOf("abc" to "ABC", "cbs" to "CBS", "nbc" to "NBC", "fox" to "FOX", "cw" to "The CW", "pbs" to "PBS",
        "telemundo" to "Telemundo", "univision" to "Univision", "unimas" to "UniMás").mapValues { (_, name) -> table.first { it.name == name } }
    private val notLocal = setOf("news", "sports", "sport", "business", "weather", "deportes", "soccer", "kids", "plus", "soul", "nation", "now", "live",
        "universo", "network", "family", "movies", "movie", "one", "food", "create", "world", "comedy", "west", "event", "extra", "golf", "tve", "novelas", "wnba", "wwe")
    private val callSign = Regex("""\b[KW][A-Z]{2,3}\b""")

    /** A local station ("FOX 53 Pittsburgh", "ABC (WABC) New York", "KNBC NBC 4") and how clearly it's one. */
    private fun local(feed: Feed): Pair<Channel, Int>? {
        val all = words(feed.name).filter { it != "us" && it != "usa" && it != "the" }
        val at = all.indexOfFirst { it in networks }
        if (at !in 0..2) return null
        val channel = networks.getValue(all[at])
        val rest = all.filterIndexed { i, word -> i != at && word !in noise }
        if (rest.any { it in notLocal }) return null
        if (rest.isEmpty()) return channel to 40
        val signed = callSign.containsMatchIn(feed.name)
        val numbered = all.getOrNull(at + 1)?.toIntOrNull()?.let { it in 2..69 } == true
        return if (signed || (at == 0 && (numbered || localGroup.containsMatchIn(feed.group)))) channel to 20 else null
    }

    private val localGroup = Regex("""\b(LOCALS?|ABC|CBS|NBC|FOX|CW|PBS)\b""", RegexOption.IGNORE_CASE)

    private fun quality(name: String): Int {
        val all = words(name)
        return when {
            "fhd" in all || "1080p" in all || "1080i" in all -> 8
            "hd" in all || "720p" in all -> 7
            "4k" in all || "uhd" in all -> 6
            "sd" in all || "lq" in all -> 1
            else -> 4
        }
    }

    private val leadTag = Regex("""^\W*([A-Za-z0-9]{2,4})\s*[|:\])]\W*""")
    private val brackets = Regex("""\[[^\]]*]|\([^)]*\)|\{[^}]*\}""")

    /** Lower-case words of a channel name, without its country tag, bracketed notes or accents. */
    private fun words(name: String): List<String> {
        val out = StringBuilder(name.length)
        val plain = name.replace(brackets, " ").ifBlank { name }
        // "US: ESPN" loses its tag; "FOX: WNYW" keeps the network.
        val tag = leadTag.find(plain)?.takeIf { SiftCountries.isTag(it.groupValues[1].uppercase()) || it.groupValues[1].lowercase() in noise }
        val bare = if (tag == null) plain else plain.substring(tag.range.last + 1).ifBlank { plain }
        for (ch in bare.lowercase()) when (ch) {
            'á', 'à', 'ã', 'â' -> out.append('a')
            'é', 'è', 'ê' -> out.append('e')
            'í' -> out.append('i')
            'ó', 'ô' -> out.append('o')
            'ú' -> out.append('u')
            'ñ' -> out.append('n')
            '&', '+' -> out.append(if (ch == '&') " and " else " plus ")
            '!', '.', '\'', '’' -> Unit
            else -> out.append(if (ch.isLetterOrDigit()) ch else ' ')
        }
        return out.split(' ').filter { it.isNotEmpty() }
    }

    private fun squash(words: List<String>): String = (if (words.size > 1 && words.first() == "the") words.drop(1) else words).joinToString("")
}
