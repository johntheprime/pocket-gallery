package com.pocketgallery.data.search

import java.util.Locale

/**
 * Offline query aliases for the 80 COCO object classes plus common English
 * synonyms, with Simplified and Traditional Chinese translations. YOLO models
 * store English `labels.txt` labels, so object search previously only matched
 * exact English queries; this table lets the same stored label match Chinese
 * (either script) and alternate English names without changing detections.
 *
 * Stored labels are still returned unchanged by [ObjectQueryMatcher] because
 * the database lookup matches the original labels exactly. Looking up a stored
 * label by an alias also lets a custom model with localized labels match
 * English and Chinese queries.
 */
object ObjectLabelAliases {

    private val CLASS_ALIASES: List<Pair<String, List<String>>> = listOf(
        "person" to listOf(
            "人", "人类", "人類", "人物", "people", "human", "man", "woman", "boy", "girl",
        ),
        "bicycle" to listOf(
            "自行车", "自行車", "单车", "單車", "脚踏车", "腳踏車", "bike", "cycle",
        ),
        "car" to listOf(
            "汽车", "汽車", "轿车", "轎車", "小汽车", "小汽車", "小轿车", "小轎車",
            "automobile", "sedan",
        ),
        "motorcycle" to listOf(
            "摩托车", "摩托車", "机车", "機車", "motorbike", "motor cycle",
        ),
        "airplane" to listOf(
            "飞机", "飛機", "客机", "客機", "航空器", "plane", "aeroplane", "jet",
        ),
        "bus" to listOf(
            "公交车", "公車", "巴士", "公共汽车", "公共汽車", "coach",
        ),
        "train" to listOf(
            "火车", "火車", "列车", "列車", "铁路列车", "鐵路列車",
            "locomotive", "railway train",
        ),
        "truck" to listOf(
            "卡车", "卡車", "货车", "貨車", "lorry", "pickup",
        ),
        "boat" to listOf(
            "船", "小船", "轮船", "輪船", "舟", "ship", "vessel", "sailboat",
        ),
        "traffic light" to listOf(
            "红绿灯", "紅綠燈", "交通灯", "交通燈", "信号灯", "信號燈",
            "traffic signal", "stoplight", "traffic lights",
        ),
        "fire hydrant" to listOf(
            "消防栓", "消火栓", "hydrant", "fireplug",
        ),
        "stop sign" to listOf(
            "停车标志", "停車標誌", "停止标志", "停止標誌", "停车牌", "停車牌",
            "stop-sign",
        ),
        "parking meter" to listOf(
            "停车计时器", "停車計時器", "停车表", "停車錶", "咪表",
        ),
        "bench" to listOf(
            "长椅", "長椅", "长凳", "長凳", "板凳", "park bench",
        ),
        "bird" to listOf(
            "鸟", "鳥", "小鸟", "小鳥",
        ),
        "cat" to listOf(
            "猫", "貓", "小猫", "小貓", "kitten", "kitty",
        ),
        "dog" to listOf(
            "狗", "小狗", "狗狗", "puppy", "pup", "hound",
        ),
        "horse" to listOf(
            "马", "馬", "骏马", "駿馬", "pony", "stallion",
        ),
        "sheep" to listOf(
            "羊", "绵羊", "綿羊", "lamb", "ewe",
        ),
        "cow" to listOf(
            "牛", "奶牛", "母牛", "cattle", "bull", "calf",
        ),
        "elephant" to listOf(
            "大象", "象",
        ),
        "bear" to listOf(
            "熊", "棕熊", "黑熊",
        ),
        "zebra" to listOf(
            "斑马", "斑馬",
        ),
        "giraffe" to listOf(
            "长颈鹿", "長頸鹿",
        ),
        "backpack" to listOf(
            "背包", "双肩包", "雙肩包", "书包", "書包",
            "rucksack", "back pack", "knapsack",
        ),
        "umbrella" to listOf(
            "雨伞", "雨傘", "伞", "傘", "parasol",
        ),
        "handbag" to listOf(
            "手提包", "手袋", "女包", "purse", "pocketbook",
        ),
        "tie" to listOf(
            "领带", "領帶", "necktie",
        ),
        "suitcase" to listOf(
            "行李箱", "旅行箱", "拉杆箱", "luggage", "baggage",
        ),
        "frisbee" to listOf(
            "飞盘", "飛盤", "飞碟", "飛碟", "flying disc",
        ),
        "skis" to listOf(
            "滑雪板", "双板", "雙板", "ski",
        ),
        "snowboard" to listOf(
            "单板滑雪板", "單板滑雪板", "滑雪单板", "滑雪單板", "单板", "單板",
            "snow board",
        ),
        "sports ball" to listOf(
            "运动球", "運動球", "球类", "球類", "球", "ball",
        ),
        "kite" to listOf(
            "风筝", "風箏",
        ),
        "baseball bat" to listOf(
            "棒球棒", "棒球棍", "球棒", "baseball club", "bat",
        ),
        "baseball glove" to listOf(
            "棒球手套", "glove", "mitt",
        ),
        "skateboard" to listOf(
            "滑板", "skate board",
        ),
        "surfboard" to listOf(
            "冲浪板", "衝浪板", "surf board",
        ),
        "tennis racket" to listOf(
            "网球拍", "網球拍", "网球拍子", "網球拍子", "racket", "racquet",
            "tennis racquet",
        ),
        "bottle" to listOf(
            "瓶子", "水瓶", "瓶", "water bottle",
        ),
        "wine glass" to listOf(
            "酒杯", "高脚杯", "高腳杯", "红酒杯", "紅酒杯", "wineglass",
        ),
        "cup" to listOf(
            "杯子", "茶杯", "咖啡杯", "mug", "teacup",
        ),
        "fork" to listOf(
            "叉子", "餐叉",
        ),
        "knife" to listOf(
            "刀", "餐刀", "刀具", "kitchen knife",
        ),
        "spoon" to listOf(
            "勺子", "汤匙", "湯匙", "匙", "teaspoon", "tablespoon",
        ),
        "bowl" to listOf(
            "碗", "碗碟",
        ),
        "banana" to listOf(
            "香蕉",
        ),
        "apple" to listOf(
            "苹果", "蘋果",
        ),
        "sandwich" to listOf(
            "三明治",
        ),
        "orange" to listOf(
            "橙子", "橘子", "橙", "柑橘", "tangerine",
        ),
        "broccoli" to listOf(
            "西兰花", "西蘭花", "花椰菜", "绿花菜", "綠花菜",
        ),
        "carrot" to listOf(
            "胡萝卜", "胡蘿蔔", "红萝卜", "紅蘿蔔",
        ),
        "hot dog" to listOf(
            "热狗", "熱狗", "hotdog", "hot-dog", "frankfurter",
        ),
        "pizza" to listOf(
            "披萨", "披薩", "比萨", "比薩", "pizza pie",
        ),
        "donut" to listOf(
            "甜甜圈", "多纳圈", "多納圈", "冬甩", "doughnut",
        ),
        "cake" to listOf(
            "蛋糕",
        ),
        "chair" to listOf(
            "椅子", "座椅", "靠椅", "seat",
        ),
        "couch" to listOf(
            "沙发", "沙發", "长沙发", "長沙發", "sofa", "settee",
        ),
        "potted plant" to listOf(
            "盆栽", "盆栽植物", "绿植", "綠植", "植物", "plant", "houseplant",
        ),
        "bed" to listOf(
            "床", "床铺", "床鋪", "床垫", "床墊", "cot",
        ),
        "dining table" to listOf(
            "餐桌", "饭桌", "飯桌", "table", "kitchen table",
        ),
        "toilet" to listOf(
            "马桶", "馬桶", "厕所", "廁所", "坐便器", "便器", "commode",
        ),
        "tv" to listOf(
            "电视", "電視", "电视机", "電視機", "television", "telly", "tv set",
        ),
        "laptop" to listOf(
            "笔记本电脑", "筆記型電腦", "笔记本", "筆記本", "手提电脑", "手提電腦",
            "laptop computer", "notebook computer", "notebook",
        ),
        "mouse" to listOf(
            "鼠标", "滑鼠", "鼠标器", "滑鼠器", "computer mouse",
        ),
        "remote" to listOf(
            "遥控器", "遙控器", "遥控", "遙控", "remote control", "clicker",
        ),
        "keyboard" to listOf(
            "键盘", "鍵盤", "computer keyboard", "keypad",
        ),
        "cell phone" to listOf(
            "手机", "手機", "电话", "電話", "行动电话", "行動電話", "移动电话", "移動電話",
            "cellphone", "mobile phone", "mobile", "phone", "smartphone",
        ),
        "microwave" to listOf(
            "微波炉", "微波爐", "microwave oven",
        ),
        "oven" to listOf(
            "烤箱", "烤炉", "烤爐", "焗炉", "焗爐",
        ),
        "toaster" to listOf(
            "烤面包机", "烤麵包機", "多士炉", "多士爐", "bread toaster",
        ),
        "sink" to listOf(
            "水槽", "洗手池", "洗碗池", "洗涤槽", "洗滌槽", "basin", "kitchen sink",
        ),
        "refrigerator" to listOf(
            "冰箱", "电冰箱", "電冰箱", "雪柜", "雪櫃", "fridge", "icebox",
        ),
        "book" to listOf(
            "书", "書", "书本", "書本", "书籍", "書籍",
        ),
        "clock" to listOf(
            "时钟", "時鐘", "钟", "鐘", "钟表", "鐘錶", "timepiece", "wall clock",
        ),
        "vase" to listOf(
            "花瓶", "flower vase",
        ),
        "scissors" to listOf(
            "剪刀", "剪子", "scissor", "shears",
        ),
        "teddy bear" to listOf(
            "泰迪熊", "玩具熊", "毛绒熊", "毛絨熊", "teddy", "stuffed bear",
            "plush bear",
        ),
        "hair drier" to listOf(
            "吹风机", "吹風機", "电吹风", "電吹風", "风筒", "風筒",
            "hair dryer", "hairdryer", "blow dryer",
        ),
        "toothbrush" to listOf(
            "牙刷", "tooth brush",
        ),
    )

    private val aliasesByClass: Map<String, List<String>> =
        CLASS_ALIASES.associate { (canonical, aliases) -> normalize(canonical) to aliases }

    /** Reverse lookup so a localized or synonym stored label still maps to its class. */
    private val classByTerm: Map<String, String> = buildMap {
        for ((canonical, aliases) in CLASS_ALIASES) {
            putIfAbsent(normalize(canonical), normalize(canonical))
            for (alias in aliases) putIfAbsent(normalize(alias), normalize(canonical))
        }
    }

    /**
     * All query terms for a stored label: the canonical class label plus its
     * English synonyms and Chinese translations. Unknown custom labels return
     * an empty list; [ObjectQueryMatcher] always also tests the stored label
     * text itself.
     */
    fun termsFor(label: String): List<String> {
        val key = normalize(label)
        val canonical = classByTerm[key] ?: return emptyList()
        return listOf(canonical) + aliasesByClass[canonical].orEmpty()
    }

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT)
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("\\s+"), " ")
}
