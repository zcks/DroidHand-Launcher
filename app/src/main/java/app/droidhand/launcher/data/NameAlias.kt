package app.droidhand.launcher.data

/**
 * 游戏名的译法归一：同一游戏在大陆/港台/英文里有不同叫法（ZELDA vs 塞尔达、
 * 马力欧 vs 马里奥、宝可梦 vs 口袋妖怪…），匹配前两边都过一遍，统一成规范词。
 */
object NameAlias {

    /** 每组第一个是规范词，后面是各种译法/别名（含英文）。按长度降序替换避免互相覆盖。 */
    private val GROUPS: List<List<String>> = listOf(
        listOf("zelda", "塞尔达", "萨尔达", "萨爾達"),
        listOf("mario", "马力欧", "马里奥", "玛利欧", "瑪利歐"),
        listOf("pokemon", "精灵宝可梦", "宝可梦", "口袋妖怪", "神奇宝贝", "寵可梦"),
        listOf("xenoblade", "异度神剑", "异度之刃", "異度神劍"),
        listOf("fireemblem", "火焰纹章", "火焰之纹章", "圣火降魔录", "聖火降魔錄"),
        listOf("donkeykong", "咚奇刚", "大金刚", "大金剛", "咚奇剛"),
        listOf("minecraft", "我的世界", "麦块"),
        listOf("kirby", "星之卡比", "卡比"),
        listOf("splatoon", "斯普拉遁", "喷射战士", "喷漆战士"),
        listOf("animalcrossing", "动物森友会", "动物之森", "动森"),
        listOf("metroid", "密特罗德", "银河战士", "銀河戰士"),
        listOf("smash", "明星大乱斗", "大乱斗"),
        listOf("switch2", "switch 2", "switch2"),
        listOf("residentevil", "生化危机", "惡靈古堡"),
        listOf("monsterhunter", "怪物猎人", "魔物獵人"),
        listOf("finalfantasy", "最终幻想", "太空战士", "最終幻想"),
        listOf("dragonquest", "勇者斗恶龙", "勇者鬥惡龍", "DQ"),
        listOf("persona", "女神异闻录", "女神異聞錄"),
        listOf("metalgear", "合金装备", "潛龍諜影", "合金裝備"),
        listOf("silenthill", "寂静岭", "沉默之丘"),
        listOf("tekken", "铁拳", "鐵拳"),
        listOf("streetfighter", "街头霸王", "快打旋风", "快打旋風"),
        listOf("sonic", "索尼克", "音速小子"),
        listOf("megaman", "洛克人", "百變金剛"),
        listOf("pacman", "吃豆人", "小精灵"),
        listOf("kingdomhearts", "王国之心", "王國之心"),
        listOf("talesof", "传说系列", "傳奇系列"),
        listOf("granblue", "碧蓝幻想", "碧藍幻想"),
        listOf("onimusha", "鬼武者"),
        listOf("devilmaycry", "鬼泣", "惡魔獵人"),
        listOf("darksouls", "黑暗之魂", "黑暗靈魂"),
        listOf("eldenring", "艾尔登法环", "艾爾登法環"),
        listOf("sekiro", "只狼"),
        listOf("diablo", "暗黑破坏神", "暗黑破壞神"),
        listOf("overwatch", "守望先锋", "鬥陣特攻"),
        listOf("dragonball", "龙珠", "七龍珠"),
        listOf("naruto", "火影忍者"),
        listOf("onepiece", "海贼王", "航海王"),
        listOf("saintseiya", "圣斗士星矢", "聖鬥士星矢"),
        listOf("lego", "乐高", "樂高"),
    )

    /** 归一化：小写 + 别名替换成规范词（规范词本身保持）。 */
    fun normalize(s: String): String {
        var t = s.lowercase()
        for (g in GROUPS) {
            val canon = g[0]
            for (alias in g.drop(1)) {
                t = t.replace(alias, canon)
            }
        }
        return t
    }
}
