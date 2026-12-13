package ru.myfit.update

/**
 * Разбор и сравнение версий-тегов релизов (semver-подобных): «v1.3.2»,
 * «1.10», «1.4.0-beta1». Терпимость к префиксу «v» обязательна: GitHub-теги
 * ведём с «v», а BuildConfig.versionName — без него.
 *
 * Правила (канон проверки обновлений myfit):
 *  - числовые части сравниваются по точкам как числа (1.10 > 1.9);
 *  - недостающие части равны нулю (1.4 == 1.4.0);
 *  - тег с пре-релизным суффиксом («-beta1», «-rc2») СТАРШЕЙ версии того же
 *    номера считается НЕ НОВОСЕЙ релиза (1.4.0-beta1 < 1.4.0) — беты
 *    пользователю не предлагаем;
 *  - build-метаданные («+build7») игнорируются (semver §10).
 */
object SemVer {

    /** Разобранная версия: числовые части + опциональный пре-релизный суффикс. */
    data class Parsed(val numbers: List<Int>, val preRelease: String?) {
        /** Короткий вид без «v» и пре-релиза: «1.4.0». */
        val core: String get() = numbers.joinToString(".")
    }

    /** «v1.3.2-beta1+7» → Parsed([1,3,2], "beta1"); мусор → null. */
    fun parse(raw: String): Parsed? {
        val s = raw.trim().removePrefix("v").removePrefix("V")
        if (s.isEmpty()) return null
        val build = s.substringBefore('+')
        val dash = build.indexOf('-')
        val corePart = if (dash >= 0) build.substring(0, dash) else build
        val pre = if (dash >= 0 && dash < build.length - 1) build.substring(dash + 1) else null
        if (corePart.isEmpty()) return null
        val parts = corePart.split('.')
        if (parts.any { it.isEmpty() || !it.all(Char::isDigit) }) return null
        val numbers = parts.map { it.toIntOrNull() ?: return null }
        return Parsed(numbers, pre)
    }

    /** >0 если [a] новее [b]; пре-релиз того же ядра старше релиза. */
    fun compare(a: Parsed, b: Parsed): Int {
        val n = maxOf(a.numbers.size, b.numbers.size)
        for (i in 0 until n) {
            val x = a.numbers.getOrElse(i) { 0 }
            val y = b.numbers.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return when {
            a.preRelease == null && b.preRelease == null -> 0
            a.preRelease == null -> 1
            b.preRelease == null -> -1
            else -> a.preRelease.compareTo(b.preRelease)
        }
    }

    /** [latest] строже [current] (обе — сырые теги/версии). Мусор → false. */
    fun isUpdate(latest: String, current: String): Boolean {
        val l = parse(latest) ?: return false
        val c = parse(current) ?: return false
        return compare(l, c) > 0
    }
}
