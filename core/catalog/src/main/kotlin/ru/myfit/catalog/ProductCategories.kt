package ru.myfit.catalog

/**
 * Категории ProductImage (ТЗ §5.3.x, владелец 13.12): 24 категории точно по
 * списку иконочных тайлов `cat_<ключ>`. :core:catalog оперирует СТРОКОВЫМИ
 * именами ресурсов ("cat_dairy") — резолвинг R.drawable делает UI-слой
 * (resources.getIdentifier), core не зависит от app-ресурсов.
 */
object ProductCategories {

    /** Канон из пиксель-арт пака владельца (24 шт, ред. 13.12 — точно этот список). */
    val KEYS = listOf(
        "bakery", "dessert", "dairy", "meat", "fish", "vegetables", "fruits",
        "nuts", "snacks", "beverages", "sauces", "frozen", "grocery", "baby",
        "household", "sport", "water", "eggs", "oils", "cheese", "breakfast",
        "fastfood", "alcohol", "medicine",
    )

    /** Имя растрового тайла категории (drawable в app, nodpi). */
    fun resName(key: String): String = "cat_$key"

    /**
     * Эвристика категории по названию RU (ключевые слова; порядок важен —
     * первый хит выигрывает). OFF-теги категорий приоритетнее (call site
     * передаёт tags первым аргументом, если есть). null — категория неизвестна
     * → PopArtIcon-генератор (вторая линия), буква (третья).
     */
    fun guess(name: String, offCategoriesTags: List<String> = emptyList()): String? {
        // 1) OFF categories_tags — точные подстроки канона.
        for (tag in offCategoriesTags) {
            val t = tag.lowercase()
            for (key in KEYS) {
                if (t.contains(key) || (key == "confectionery" && t.contains("confections")) ||
                    (key == "water" && t.contains("waters")) ||
                    (key == "cheese" && t.contains("cheeses"))
                ) return key
            }
            if (t.contains("dairies")) return "dairy"
            if (t.contains("meats") || t.contains("poultry")) return "meat"
            if (t.contains("fish")) return "fish"
            if (t.contains("breads") || t.contains("pastries")) return "bakery"
            if (t.contains("snacks")) return "snacks"
            if (t.contains("breakfast")) return "breakfast"
            if (t.contains("beverages")) return "beverages"
            if (t.contains("cleaning") || t.contains("household")) return "household"
            if (t.contains("alcoholic")) return "alcohol"
            if (t.contains("frozen")) return "frozen"
            if (t.contains("sauces")) return "sauces"
            if (t.contains("spread")) return "oils"
            if (t.contains("nuts")) return "nuts"
            if (t.contains("fruit")) return "fruits"
            if (t.contains("vegetable")) return "vegetables"
            if (t.contains("dessert") || t.contains("sweet")) return "dessert"
            if (t.contains("baby")) return "baby"
            if (t.contains("supplement") || t.contains("protein")) return "sport"
        }
        // 2) Ключевые слова названия (RU; регистронезависимо, подстроки).
        val n = name.lowercase()
        fun has(vararg words: String) = words.any { n.contains(it) }
        return when {
            has("творог", "йогурт", "кефир", "молоко", "сметан", "ряженк", "простокваш", "молочн") -> "dairy"
            has("сыр", "пармезан", "моцарелл", "чеддер", "плавлен") -> "cheese"
            has("колбас", "сосиск", "сардельк", "шпикачк", "ветчин", "бекон", "карбонад") -> "meat"
            has("куриц", "индейк", "индюш", "говяд", "свинин", "баранин", "кролик", "фарш", "стейк", "филе кури", "мяс", "уток", "гус") -> "meat"
            has("рыба", "лосос", "сёмуг", "семга", "горбуш", "треск", "минтай", "палтус", "камбала", "мойва", "сельд", "скумб", "тунц", "морепродукт", "креветк", "кальмар", "миди", "краб", "икра", "консеры рыб") -> "fish"
            has("хлеб", "батон", "булк", "батоном", "лаваш", "лепёшк", "тост", "круассан", "булочн", "выпечк", "печень", "сухар") -> "bakery"
            has("круассан") -> "bakery"
            has("макарон", "спагетти", "паст", "лапш", "вермишел", "феттучин", "пельмен", "вареник", "мант") -> "frozen"
            has("пицц", "бургер", "наггетс", "наггетс", "хот-дог", "шаурм", "докторская", "быстр") -> "fastfood"
            has("конфет", "шоколад", "печенье", "торт", "пирожн", "вафел", "зефир", "пастил", "мармелад", "халва", "козинак", "сладост", "десерт", "морожен") -> "dessert"
            has("карамел", "ирис", "батончик", "чипсы", "сухарик", "попкорн", "семечк", "фисташк сол") -> "snacks"
            has("орех", "миндал", "кешью", "фундук", "арахис", "фундучн", "грецкий", "кедров", "семечк подсолн", "тыквен семечк", "семецк") -> "nuts"
            has("кетчуп", "майонез", "соус", "горчиц", "аджик", "ткемал", "сармак", "сальса", "песто", "демиглас") -> "sauces"
            has("масло слив", "масло растит", "подсолнечн", "оливк", "ольра", "топлён", "маргарин", "спред") -> "oils"
            has("овощ", "помидор", "огурц", "картофел", "морков", "капуст", "брокколи", "цветн капуст", "перец", "баклажан", "кабачк", "лук", "чеснок", "зелен", "укроп", "петрушк", "салат лист", "шпинат", "гриб", "шампиньон") -> "vegetables"
            // baby раньше fruits/vegetables: «детское пюре яблоко-банан» — baby, не fruits.
            has("детск", "малыш", "прикорм", "пюре баноч") -> "baby"
            has("фрукт", "яблок", "груш", "банан", "апельсин", "мандарин", "виноград", "клубник", "земляник", "малин", "черник", "голубик", "персик", "абрикос", "слив", "ананас", "манго", "киви", "гранат", "айва", "инжир", "финик", "черешн", "смородин", "крыжовник", "облепих") -> "fruits"
            has("круп", "рис", "гречк", "овсян", "геркулес", "манк", "пшен", "перловк", "булгур", "куск", "мука", "сахар", "соль", "макаронн изв", "специ", "пряност", "приправ", "чай", "кофе") -> "grocery"
            has("вода", "минеральн", "газирован") -> "water"
            has("лимонад", "морс", "сок ", "сок,", "сок", "напиток", "энергетик", "тоник", "кола", "фанта", "спрайт", "безалкогольн") -> "beverages"
            has("пиво", "вино", "водк", "коньяк", "шампан", "виски", "ром ", "джин") -> "alcohol"
            has("бытовая", "средств для стир", "мыть", "хим", "салфетк", "бумажн полот", "губк") -> "household"
            has("яйц", "яйца", "омлет") -> "eggs"
            has("детск", "малыш", "прикорм", "пюре баноч") -> "baby"
            has("быстров", "заморожен", " полуфабрикат", "полуфабрикат", "котлет замор") -> "frozen"
            has("протеин", "бцаа", "bcaa", "гейнер", "спортивн", "витамин", "добавк пищев", "aminokislot", "аминокислот", "креатин") -> "sport"
            has("лекарств", "таблетк", "капли", "аскорбин", "аспирин", "ибупрофен", "аптек") -> "medicine"
            else -> null
        }
    }
}
