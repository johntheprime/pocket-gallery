package com.pocketgallery.data.search

/**
 * Offline bridge between Chinese queries and the English-only CLIP text tower.
 *
 * The bundled MobileCLIP tokenizer has no CJK vocabulary: unrelated Chinese
 * queries all land near cosine 0.9, so the semantic half is disabled for them
 * (see [SearchQuery.hasUnsupportedSemanticScript]). Instead of shipping a
 * multilingual encoder (or an online translation call), this table maps common
 * photo-search concepts — Simplified and Traditional — to short English
 * phrases the existing text tower understands. Matching is longest-first, so
 * "圆框眼镜" wins over "眼镜", and unknown characters are skipped. A query with
 * no known concept returns null and stays lexical-only.
 */
object ChineseVisualLexicon {

    private val RAW: List<Pair<String, String>> = listOf(
        // People and activities.
        "孩子们在玩耍|孩子們在玩耍" to "children playing",
        "儿童|兒童" to "child",
        "孩子们|孩子們" to "children",
        "孩子|小孩" to "child",
        "自拍" to "selfie",
        "女孩" to "girl",
        "男孩" to "boy",
        "男人" to "man",
        "女人" to "woman",
        "情侣|情侶" to "couple",
        "家庭" to "family",
        "朋友" to "friends",
        "婴儿|嬰兒" to "baby",
        "婚礼|婚禮" to "wedding",
        "派对|派對" to "party",
        "人群" to "crowd",
        "运动员|運動員" to "athlete",
        "微笑" to "smiling",
        "跑步" to "running",
        "游泳" to "swimming",
        "爬山" to "hiking",
        "旅行" to "travel",
        "购物|購物" to "shopping",
        "做饭|做飯" to "cooking",
        "工作" to "work",
        "学习|學習" to "study",
        "阅读|閱讀" to "reading",
        "唱歌" to "singing",
        "跳舞" to "dancing",
        "睡觉|睡覺" to "sleeping",
        "玩耍" to "playing",
        "运动|運動" to "sport",
        "看电影|看電影" to "watching a movie",
        // Animals.
        "熊猫|熊貓" to "panda",
        "兔子" to "rabbit",
        "老虎" to "tiger",
        "猫|貓" to "cat",
        "狗" to "dog",
        "鸟|鳥" to "bird",
        "鱼|魚" to "fish",
        "马|馬" to "horse",
        "牛" to "cow",
        "羊" to "sheep",
        "熊" to "bear",
        "动物|動物" to "animal",
        // Food.
        "冰淇淋" to "ice cream",
        "火锅|火鍋" to "hotpot",
        "咖啡" to "coffee",
        "蛋糕" to "cake",
        "面包|麵包" to "bread",
        "水果" to "fruit",
        "苹果|蘋果" to "apple",
        "香蕉" to "banana",
        "西瓜" to "watermelon",
        "啤酒" to "beer",
        "饮料|飲料" to "drink",
        "早餐" to "breakfast",
        "午餐" to "lunch",
        "晚餐" to "dinner",
        "餐厅|餐廳" to "restaurant",
        "厨房|廚房" to "kitchen",
        "甜点|甜點" to "dessert",
        "寿司|壽司" to "sushi",
        "米饭|米飯" to "rice",
        "烧烤|燒烤" to "barbecue",
        "奶茶" to "milk tea",
        "美食" to "food",
        "食物" to "food",
        "菜|菜肴|菜餚" to "dish",
        "面条|麵條|面|麵" to "noodles",
        // Scenery and nature.
        "风景|風景" to "landscape",
        "海边|海邊" to "beach",
        "沙滩|沙灘" to "beach",
        "瀑布" to "waterfall",
        "森林" to "forest",
        "草地" to "grass",
        "日落" to "sunset",
        "日出" to "sunrise",
        "夜景" to "night view",
        "城市" to "city",
        "街道" to "street",
        "建筑|建築" to "building",
        "彩虹" to "rainbow",
        "月亮" to "moon",
        "星星" to "stars",
        "太阳|太陽" to "sun",
        "公园|公園" to "park",
        "花园|花園" to "garden",
        "机场|機場" to "airport",
        "车站|車站" to "station",
        "地铁|地鐵" to "subway",
        "大海|海" to "sea",
        "山" to "mountain",
        "湖" to "lake",
        "河|河流" to "river",
        "树|樹" to "tree",
        "花|花朵" to "flower",
        "花纹|花紋" to "pattern",
        "布料" to "fabric",
        "天空" to "sky",
        "云|雲" to "cloud",
        "雪" to "snow",
        "雨" to "rain",
        "桥|橋" to "bridge",
        // Objects and places.
        "自行车|自行車" to "bicycle",
        "摩托车|摩托車" to "motorcycle",
        "汽车|汽車" to "car",
        "火车|火車" to "train",
        "飞机|飛機" to "airplane",
        "船" to "boat",
        "笔记本电脑|筆記本電腦" to "laptop",
        "电脑|電腦" to "computer",
        "手机|手機" to "phone",
        "电视|電視" to "television",
        "相机|相機" to "camera",
        "圆框眼镜|圓框眼鏡" to "round glasses",
        "太阳眼镜|太陽眼鏡|太阳镜|太陽鏡|墨镜|墨鏡" to "sunglasses",
        "眼镜框|眼鏡框|镜框|鏡框|眼镜架|眼鏡架" to "eyeglasses",
        "近视镜|近視鏡|老花镜|老花鏡|读书镜|讀書鏡" to "reading glasses",
        "隐形眼镜|隱形眼鏡|美瞳" to "contact lens",
        "护目镜|護目鏡|防风镜|防風鏡" to "goggles",
        "眼镜|眼鏡" to "glasses",
        "手表|手錶" to "watch",
        "耳机|耳機" to "headphones",
        "键盘|鍵盤" to "keyboard",
        "鼠标|鼠標|滑鼠" to "computer mouse",
        "书|書" to "book",
        "背包|包" to "backpack",
        "鞋|鞋子" to "shoes",
        "衣服" to "clothing",
        "帽子" to "hat",
        "家具" to "furniture",
        "桌子" to "table",
        "椅子" to "chair",
        "床" to "bed",
        "沙发|沙發" to "sofa",
        "灯|燈" to "lamp",
        "窗户|窗戶" to "window",
        "门|門" to "door",
        "房子|房屋" to "house",
        "房间|房間" to "room",
        "玩具" to "toy",
        "吉他" to "guitar",
        "钢琴|鋼琴" to "piano",
        "花束" to "bouquet",
        "礼物|禮物" to "gift",
        "管子" to "a tube",
        "一根管子" to "a tube",
        // Screenshots and documents.
        "股票行情截图|股票行情截圖" to "stock market screenshot",
        "聊天截图|聊天截圖" to "chat screenshot",
        "截图|截圖" to "screenshot",
        "屏幕|螢幕" to "screen",
        "聊天记录|聊天記錄" to "chat history",
        "聊天" to "chat",
        "微信" to "wechat",
        "消息" to "message",
        "通知" to "notification",
        "联系人|聯絡人" to "contacts",
        "邮件|郵件" to "email",
        "文档|文檔|文件" to "document",
        "表格" to "spreadsheet",
        "发票|發票" to "receipt",
        "账单|帳單" to "bill",
        "付款|支付" to "payment",
        "二维码|二維碼" to "qr code",
        "地图|地圖" to "map",
        "导航|導航" to "navigation",
        "新闻|新聞" to "news",
        "文章" to "article",
        "股票" to "stock",
        "行情" to "stock market",
        "游戏|遊戲" to "game",
        "表情包" to "sticker",
        "视频|視頻|影片" to "video",
        "音乐|音樂" to "music",
        "播客" to "podcast",
        "网页|網頁" to "website",
        "设置|設定" to "settings",
        "通讯录|通訊錄" to "contacts",
        "日历|日曆" to "calendar",
        "天气|天氣" to "weather",
        "密码|密碼" to "password",
        "登录|登錄|登入" to "login",
        "数据|數據" to "data",
        "报表|報表|报告|報告" to "report",
        "合同" to "contract",
        "简历|簡歷" to "resume",
        "身份证|身份證" to "id card",
        "银行卡|銀行卡" to "bank card",
        "余额|餘額" to "balance",
        "价格|價格" to "price",
        "订单|訂單" to "order",
        "购物车|購物車" to "shopping cart",
        "图片|圖片" to "picture",
        "照片" to "photo",
        "相册|相簿" to "album",
        // Colours.
        "红色|紅色" to "red",
        "蓝色|藍色" to "blue",
        "绿色|綠色" to "green",
        "黄色|黃色" to "yellow",
        "黑色" to "black",
        "白色" to "white",
        "紫色" to "purple",
        "粉色|粉紅色" to "pink",
        "橙色" to "orange",
        "灰色" to "gray",
        "棕色|咖啡色" to "brown",
    )

    /** First character → aliases, longest alias first for greedy matching. */
    private val BY_FIRST: Map<Char, List<Pair<String, String>>> = buildMap {
        val buckets = HashMap<Char, MutableList<Pair<String, String>>>()
        for ((aliases, english) in RAW) {
            for (alias in aliases.split('|')) {
                if (alias.isEmpty()) continue
                buckets.getOrPut(alias[0]) { ArrayList() }.add(alias to english)
            }
        }
        for ((first, entries) in buckets) {
            put(first, entries.sortedByDescending { it.first.length })
        }
    }

    /**
     * Maps Chinese concepts in [raw] to English, keeping Latin words and digits
     * in place. Returns null when nothing was recognised, so the caller can
     * stay lexical-only rather than search on an empty prompt.
     */
    fun translate(raw: String): String? {
        if (raw.isBlank()) return null
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val hit = BY_FIRST[raw[i]]?.firstOrNull { raw.startsWith(it.first, i) }
            if (hit != null) {
                if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                out.append(hit.second)
                i += hit.first.length
                continue
            }
            val cp = raw.codePointAt(i)
            if (cp < 0x80) {
                out.appendCodePoint(cp)
            } else {
                // Unknown Han/kana/punctuation: a separator, not a token.
                out.append(' ')
            }
            i += Character.charCount(cp)
        }
        return out.toString()
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { null }
    }
}
