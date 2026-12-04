-- ============================================================================
-- 「城隅 · CORNER」阶段一高颜值演示种子数据 v0 (seed-corner-demo.sql)
-- 前置条件：请先执行 hmdp.sql -> rocketmq-seckill-migration.sql -> fullstack-v2-migration.sql
-- 包含：10大现代生活美学分类、12位创作者画像(演示账号 13686869696 / 密码 123456)、
--      4条杂志专题Banner、20家杭州真实坐标好店(100%本地高清实拍图)、
--      8张限时好价/日常礼遇券、30篇带精确宽高比的零CLS高清实拍笔记、24条两级评论与社交图谱。
-- ============================================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- 1. 重塑 10 大现代生活美学分类
TRUNCATE TABLE `tb_shop_type`;
INSERT INTO `tb_shop_type` (`id`, `name`, `icon`, `sort`) VALUES
(1, '精品咖啡', '/imgs/seed/types/type-1.svg', 1),
(2, 'Bistro 料理', '/imgs/seed/types/type-2.svg', 2),
(3, '特调酒馆', '/imgs/seed/types/type-3.svg', 3),
(4, '手作烘焙', '/imgs/seed/types/type-4.svg', 4),
(5, '独立书店', '/imgs/seed/types/type-5.svg', 5),
(6, '艺术展馆', '/imgs/seed/types/type-6.svg', 6),
(7, '黑胶买手', '/imgs/seed/types/type-7.svg', 7),
(8, '城市露营', '/imgs/seed/types/type-8.svg', 8),
(9, '新中式茶室', '/imgs/seed/types/type-9.svg', 9),
(10, '疗愈 SPA', '/imgs/seed/types/type-10.svg', 10);

-- 2. 创作者与演示用户（保留高ID压测用户兼容，覆写 1..12 为高审美达人，默认密码统一为 123456）
INSERT INTO `tb_user` (`id`, `phone`, `password`, `nick_name`, `icon`) VALUES
(1, '13686869696', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '林知夏', '/imgs/seed/avatars/avatar-1.svg'),
(2, '13838411438', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '周予安', '/imgs/seed/avatars/avatar-2.svg'),
(3, '13912345603', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '苏晚晴', '/imgs/seed/avatars/avatar-3.svg'),
(4, '13456789011', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '陆景行', '/imgs/seed/avatars/avatar-4.svg'),
(5, '13456789001', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '沈清欢', '/imgs/seed/avatars/avatar-5.svg'),
(6, '13456762069', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '叶知秋', '/imgs/seed/avatars/avatar-6.svg'),
(7, '13700001007', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '顾言蹊', '/imgs/seed/avatars/avatar-7.svg'),
(8, '13700001008', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '陈屿森', '/imgs/seed/avatars/avatar-8.svg'),
(9, '13700001009', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '许嘉禾', '/imgs/seed/avatars/avatar-9.svg'),
(10, '13688668889', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '温叙白', '/imgs/seed/avatars/avatar-10.svg'),
(11, '13688668890', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '纪棠梨', '/imgs/seed/avatars/avatar-11.svg'),
(12, '13688668891', 'cornersalt2026demo01@333191f92774830793d5895e636146b0', '唐望舒', '/imgs/seed/avatars/avatar-12.svg')
ON DUPLICATE KEY UPDATE
  `phone` = VALUES(`phone`),
  `password` = VALUES(`password`),
  `nick_name` = VALUES(`nick_name`),
  `icon` = VALUES(`icon`);

REPLACE INTO `tb_user_info` (`user_id`, `city`, `introduce`, `fans`, `followee`, `gender`, `birthday`, `credits`, `level`) VALUES
(1, '杭州', '城市角落漫游者，偏爱浅烘手冲与傍晚的自然酒馆。', 128, 6, 1, '1997-09-16', 320, 1),
(2, '杭州', '建筑摄影师，周末常驻天目里与大运河畔。', 96, 5, 0, '1997-09-16', 210, 1),
(3, '杭州', '独立烘焙研习生，收集全城最好吃的可颂与无花果挞。', 84, 4, 1, '1997-09-16', 180, 1),
(4, '上海', '黑胶与爵士乐迷，在夜色里寻找有好声音的小酒馆。', 62, 4, 0, '1997-09-16', 150, 1),
(5, '杭州', '器物与茶事记录者，喜欢雨天看青苔的窗边席位。', 75, 5, 1, '1997-09-16', 195, 1),
(6, '杭州', 'Bistro 主厨朋友多，专挑不踩雷的季节菜单。', 53, 3, 0, '1997-09-16', 120, 1),
(7, '杭州', '纸质书重度依赖，偏爱独立出版与展陈设计。', 49, 3, 1, '1997-09-16', 90, 1),
(8, '杭州', '山系露营玩家，在城郊草坪搭起周末乌托邦。', 41, 3, 0, '1997-09-16', 110, 1),
(9, '杭州', '芳疗与冥想爱好者，专注身心松弛的小众空间。', 38, 2, 1, '1997-09-16', 85, 1),
(10, '杭州', '杂志视觉编辑，用胶片记录街角好店。', 67, 4, 0, '1997-09-16', 140, 1),
(11, '杭州', '甜品胃与微醺派，永远为季节限定心动。', 33, 3, 1, '1997-09-16', 70, 1),
(12, '杭州', '老社区咖啡地图绘制中。', 29, 2, 0, '1997-09-16', 60, 1);

-- 3. 首页杂志专题横幅 tb_banner（100% 高清实拍图）
TRUNCATE TABLE `tb_banner`;
INSERT INTO `tb_banner` (`id`, `title`, `sub_title`, `tag`, `image`, `target_type`, `target_id`, `sort`, `status`) VALUES
(1, '秋日街角咖啡漫游地图', '走访杭州 8 间阳光穿过梧桐叶的独立烘焙吧台与庭院手冲席。', 'ISSUE 01 · 城市寻味企划', '/imgs/seed/photos/hero-coffee-bar.jpg', 'shop', 1, 1, 1),
(2, '暮色烛光与自然酒微醺季', '主理人限定双人炭火熟成赏味券今日整点限量发售，低至 5.6 折。', 'LIVE DROPS · 限时好价专场', '/imgs/seed/photos/hero-bistro-wine.jpg', 'drops', 2, 2, 1),
(3, '工业遗存里的天光与器物展', '走进丝联老厂房与天目里，在混凝土、洞石与纸页之间度过缓慢午后。', 'ISSUE 02 · 空间与阅读档案', '/imgs/seed/photos/hero-art-gallery.jpg', 'shop', 11, 3, 1),
(4, '香樟林下的一日逃离计划', '无需远行，25 分钟抵达溪畔天幕，把手冲壶与晚风装进周末。', 'WEEKEND · 城郊微度假', '/imgs/seed/photos/glamping-canopy.jpg', 'shop', 15, 4, 1);

-- 4. 20 家杭州核心商圈精选好店（覆盖全部 10 个分类，100% 本地高清实拍图）
TRUNCATE TABLE `tb_shop`;
INSERT INTO `tb_shop` (`id`, `name`, `type_id`, `cover`, `images`, `tags`, `intro`, `phone`, `city`, `area`, `address`, `x`, `y`, `avg_price`, `sold`, `comments`, `score`, `open_hours`, `featured`) VALUES
(1, '隅光手冲咖啡馆 · Roastery', 1, '/imgs/seed/photos/hero-coffee-bar.jpg', '/imgs/seed/photos/hero-coffee-bar.jpg,/imgs/seed/photos/osmanthus-coldbrew.jpg,/imgs/seed/photos/bakery-latte.jpg', '单一产地手冲,庭院阳光,自家烘焙', '藏在天目里梧桐影下的原木吧台，每日供应三支埃塞与巴拿马微批次浅烘手冲。', '0571-86012011', '杭州', '天目里', '西湖区天目山路398号1号楼沿街庭院', 120.09882, 30.26845, 58, 4620, 418, 49, '08:30-20:00', 1),
(2, '苔痕铁皮屋咖啡 Moss Drip', 1, '/imgs/seed/photos/osmanthus-coldbrew.jpg', '/imgs/seed/photos/osmanthus-coldbrew.jpg,/imgs/seed/photos/hero-coffee-bar.jpg', '社区街角,冷萃特调,宠物友好', '大兜路老墙根下的八平米独立咖啡屋，桂花乌龙冷萃与黄油曲奇是熟客暗号。', '0571-86012012', '杭州', '大关/拱宸桥', '拱墅区大兜路历史街区112号', 120.14895, 30.30126, 42, 3180, 276, 48, '09:00-19:30', 0),
(3, '琥珀小馆 Bistro Ambre', 2, '/imgs/seed/photos/hero-bistro-wine.jpg', '/imgs/seed/photos/hero-bistro-wine.jpg,/imgs/seed/photos/bistro-roast.webp,/imgs/seed/photos/pasta-cream.webp,/imgs/seed/photos/seabass-herb.webp', '炭火熟成牛排,自然酒单,露台烛光', '主理人从里昂归来后创立的季节小酒馆，以果木炭烤战斧与百款小农自然酒闻名。', '0571-86012013', '杭州', '湖滨/嘉里中心', '拱墅区延安路385号嘉里中心内街1F', 120.16342, 30.26185, 268, 5890, 612, 49, '11:30-14:30,17:30-23:00', 1),
(4, '小筑里花园西厨 Botanica', 2, '/imgs/seed/photos/garden-table.webp', '/imgs/seed/photos/garden-table.webp,/imgs/seed/photos/wine-evening.webp,/imgs/seed/photos/roast-goose.webp', '温室花园,约会首选,手工意面', '被蕨类与鲜花环绕的玻璃房餐厅，傍晚亮起烛光时仿佛置身南法私家花园。', '0571-86012014', '杭州', '远洋乐堤港', '拱墅区丽水路66号远洋乐堤港一期庭院', 120.14666, 30.31274, 196, 4120, 489, 48, '11:00-22:00', 0),
(5, '针落黑胶威士忌吧 Needle & Oak', 3, '/imgs/seed/photos/cocktail-vinyl.jpg', '/imgs/seed/photos/cocktail-vinyl.jpg,/imgs/seed/photos/wine-evening.webp,/imgs/seed/photos/vintage-vinyl-loft.jpg', '黑胶聆听室,手工冰球,经典古典鸡尾酒', '整面胡桃木黑胶墙每晚播放爵士原盘，调酒师手凿透明冰球呈现烟熏古典。', '0571-86012015', '杭州', '南宋御街', '上城区中山中路218号二楼暗门', 120.16954, 30.24692, 148, 2940, 334, 49, '19:00-02:00', 1),
(6, '运河微醺实验室 Canal Sip', 3, '/imgs/seed/photos/canal-craft-ipa.jpg', '/imgs/seed/photos/canal-craft-ipa.jpg,/imgs/seed/photos/cocktail-vinyl.jpg', '临河露台,精酿Taproom,果味酸啤', '坐拥拱宸桥畔夜色河风，十二个生啤酒头每周轮换国内独立酒厂季节鲜酿。', '0571-86012016', '杭州', '拱宸桥/上塘', '拱墅区桥西直街46号临河铺', 120.14218, 30.31942, 112, 2410, 219, 47, '17:30-01:30', 0),
(7, '麦浪与黄油层酥铺 Maison Levain', 4, '/imgs/seed/photos/bakery-latte.jpg', '/imgs/seed/photos/bakery-latte.jpg,/imgs/seed/photos/french-toast.webp,/imgs/seed/photos/hero-coffee-bar.jpg', '法式鲁邦种,现烤可颂,无花果挞', '每天清晨七点第一炉AOP发酵黄油可颂出炉，酥皮簌簌作响，配澳白绝佳。', '0571-86012017', '杭州', '武林路', '拱墅区凤起路312号街角白房子', 120.15928, 30.26734, 65, 7350, 845, 49, '08:00-20:30', 1),
(8, '栗子山丘手作甜品店 Mont Chestnut', 4, '/imgs/seed/photos/french-toast.webp', '/imgs/seed/photos/french-toast.webp,/imgs/seed/photos/iced-milk-tea.webp,/imgs/seed/photos/bakery-latte.jpg', '法式蒙布朗,低糖开心果泡芙,下午茶', '坚持当日现打动物奶油与自熬糖渍栗子泥，小而安静的四张原木圆桌。', '0571-86012018', '杭州', '运河上街', '拱墅区金华路80号漫步街区106室', 120.15052, 30.32523, 56, 3690, 312, 48, '11:00-20:00', 0),
(9, '纸间集独立书店 Folio & Press', 5, '/imgs/seed/photos/bookstore-vinyl.jpg', '/imgs/seed/photos/bookstore-vinyl.jpg,/imgs/seed/photos/old-bookshop-print.jpg', '建筑摄影画册,独立杂志,黑胶试听角', '专注建筑、设计与独立摄影出版物的选书空间，靠窗皮椅永远留给安静阅读的人。', '0571-86012019', '杭州', '天目里', '西湖区天目山路398号7号楼2F', 120.09945, 30.26912, 48, 2860, 356, 49, '10:00-21:30', 1),
(10, '北山旧书与版画社 Imprint Studio', 5, '/imgs/seed/photos/old-bookshop-print.jpg', '/imgs/seed/photos/old-bookshop-print.jpg,/imgs/seed/photos/bookstore-vinyl.jpg', '绝版艺术书,铜版画工坊,西湖散步', '民国老别墅改造的书房与版画展示室，推窗即见梧桐树冠。', '0571-86012020', '杭州', '北山街/西湖', '西湖区北山街64号后院', 120.14628, 30.26105, 52, 1590, 178, 48, '10:30-19:00', 0),
(11, '留白当代美术馆 Blank Space Gallery', 6, '/imgs/seed/photos/hero-art-gallery.jpg', '/imgs/seed/photos/hero-art-gallery.jpg,/imgs/seed/photos/analog-darkroom.jpg', '天光展厅,器物个展,洞石展台', '丝联老厂房改建的极简混凝土美术馆，自然天光倾泻而下，每双月更新青年陶艺与当代摄影展。', '0571-86012021', '杭州', '丝联166', '拱墅区金华南路189号丝联166创意园A3', 120.14861, 30.31862, 80, 3420, 405, 49, '10:00-18:30', 1),
(12, '光影暗房影像艺术馆 Silver Halide', 6, '/imgs/seed/photos/analog-darkroom.jpg', '/imgs/seed/photos/analog-darkroom.jpg,/imgs/seed/photos/hero-art-gallery.jpg', '银盐胶片展,手工暗房体验,艺术衍生品', '保留传统银盐冲印暗房的摄影画廊，周末开放宝丽来移膜手工课。', '0571-86012022', '杭州', '凤凰山脚', '上城区凤凰山脚路7号园区B2', 120.15836, 30.22485, 68, 1280, 142, 47, '10:30-18:00', 0),
(13, '回声黑胶与中古买手仓 Echo Archive', 7, '/imgs/seed/photos/vintage-vinyl-loft.jpg', '/imgs/seed/photos/vintage-vinyl-loft.jpg,/imgs/seed/photos/cocktail-vinyl.jpg,/imgs/seed/photos/bookstore-vinyl.jpg', '日版CityPop黑胶,中古丹麦家具,设计师香氛', '三百平米红砖买手仓库，淘得到七十年代爵士首版黑胶与北欧柚木边柜。', '0571-86012023', '杭州', '东信和创园', '西湖区留和路139号东信和创园31幢', 120.05124, 30.23688, 160, 1890, 226, 48, '11:00-19:30', 0),
(14, '织物与器物选品屋 Linen & Clay', 7, '/imgs/seed/photos/tea-courtyard.jpg', '/imgs/seed/photos/tea-courtyard.jpg,/imgs/seed/photos/hero-art-gallery.jpg', '手工粗陶,亚麻家居,小众木质香', '汇集二十余位独立手工艺人的日常器物买手店，每一只杯盏都有手工修坯痕迹。', '0571-86012024', '杭州', '南山路', '上城区南山路178号沿街二层', 120.15982, 30.24365, 135, 1460, 168, 48, '10:30-20:30', 0),
(15, '樟林日落天幕营地 Canopy & Pine', 8, '/imgs/seed/photos/glamping-canopy.jpg', '/imgs/seed/photos/glamping-canopy.jpg,/imgs/seed/photos/sunset-paddleboard.jpg', '香樟草坪天幕,手冲野餐篮,日落篝火', '距离市区仅二十五分钟车程的河谷香樟林，提供全套棉布天幕、珐琅手冲壶与炭火下午茶。', '0571-86012025', '杭州', '西溪/龙坞', '西湖区龙坞茶镇长埭村溪畔草坪1号', 120.04685, 30.19842, 188, 2750, 319, 49, '10:00-21:00', 0),
(16, '运河桨板与草坪俱乐部 Paddle Nomad', 8, '/imgs/seed/photos/sunset-paddleboard.jpg', '/imgs/seed/photos/sunset-paddleboard.jpg,/imgs/seed/photos/glamping-canopy.jpg', '日落桨板体验,草坪躺椅,新手友好', '教练带队划过落日余晖下的水面，上岸后有一杯冰镇接骨木花苏打。', '0571-86012026', '杭州', '北部新城', '拱墅区杭行路运河生态湾码头', 120.12896, 30.33725, 138, 1920, 194, 47, '09:30-19:00', 0),
(17, '听雨轩苔庭茶室 Celadon Tea House', 9, '/imgs/seed/photos/tea-courtyard.jpg', '/imgs/seed/photos/tea-courtyard.jpg,/imgs/seed/photos/nitro-tea-bar.jpg', '雨打青苔庭院,炭焙岩茶,宋式点茶', '白墙黛瓦围合出一方青苔水院，主理人以景德镇手捏青瓷冲泡明前狮峰与陈年白茶。', '0571-86012027', '杭州', '灵隐/法云弄', '西湖区梅灵北路双峰新村28号独立院落', 120.11654, 30.23642, 158, 3120, 382, 49, '10:00-21:00', 0),
(18, '山岚冷泡茶寮 Mist Tea Bar', 9, '/imgs/seed/photos/nitro-tea-bar.jpg', '/imgs/seed/photos/nitro-tea-bar.jpg,/imgs/seed/photos/tea-courtyard.jpg', '氮气冷萃茶,手作和果子,极简茶席', '把传统东方原叶茶做成现代吧台体验，凤凰单丛氮气茶果香绵密。', '0571-86012028', '杭州', '湖滨银泰', '上城区平海路68号内庭一层', 120.16492, 30.25618, 72, 2240, 208, 48, '10:30-21:30', 0),
(19, '颂钵与雪松疗愈馆 Cedar Sanctuary', 10, '/imgs/seed/photos/cedar-wellness-spa.jpg', '/imgs/seed/photos/cedar-wellness-spa.jpg,/imgs/seed/photos/tea-courtyard.jpg', '喜马拉雅颂钵音疗,有机雪松精油,独立冥想室', '步入即闻大西洋雪松与佛手柑香气，六十分钟热石芳疗让紧绷肩颈彻底松弛。', '0571-86012029', '杭州', '钱江新城', '上城区富春路万象城悦府商铺203', 120.21456, 30.25284, 328, 1760, 245, 49, '11:00-22:30', 0),
(20, '云汐热石草本 SPA Cloud Retreat', 10, '/imgs/seed/photos/cedar-wellness-spa.jpg', '/imgs/seed/photos/cedar-wellness-spa.jpg,/imgs/seed/photos/nitro-tea-bar.jpg', '泰式草球热敷,私密汤屋,舒缓助眠', '全预约制一客一室，结束后奉上一碗温热的桃胶桂圆甜汤。', '0571-86012030', '杭州', '远洋乐堤港', '拱墅区丽水路58号远洋国际B座3F', 120.14983, 30.31211, 260, 1430, 162, 48, '11:00-23:00', 0);

-- 5. 限时好价秒杀券与日常到店礼遇券（使用相对当前时间动态窗口，导入即生效）
TRUNCATE TABLE `tb_voucher`;
TRUNCATE TABLE `tb_seckill_voucher`;

INSERT INTO `tb_voucher` (`id`, `shop_id`, `title`, `sub_title`, `cover`, `tag`, `rules`, `pay_value`, `actual_value`, `type`, `status`) VALUES
(1, 1, '隅光手冲 · 双杯微批次品鉴礼遇券', '含巴拿马瑰夏/埃塞日晒任选2杯 + 手作司康1份', '/imgs/seed/photos/hero-coffee-bar.jpg', '主理人首发 · 5.8折', '周一至周日 09:00-19:30 可用\\n免预约，到店出示动态核销码即可\\n每人限购 1 张，不兑现不找零', 6800, 11800, 1, 1),
(2, 3, '琥珀小馆 · 烛光炭烤战斧双人赏味套餐', '果木熟成眼肉牛排300g + 黑松露意面 + 自然酒2杯', '/imgs/seed/photos/hero-bistro-wine.jpg', '黑金秒杀 · 5.5折', '晚市 17:30-22:00 可用，建议提前电话留座\\n单次限用 1 张，酒水可更换无酒精特调', 29800, 53800, 1, 1),
(3, 7, '麦浪层酥铺 · 早安可颂与澳白双人早午餐', 'AOP黄油可颂2只 + 无花果挞1枚 + 意式咖啡2杯', '/imgs/seed/photos/bakery-latte.jpg', '人气疯抢 · 6.2折', '全天营业时段通用\\n当日现烤售完可顺延次日核销', 7900, 12800, 1, 1),
(4, 17, '听雨轩茶室 · 苔庭窗席双人岩茶慢叙席位', '正岩肉桂/老白茶任选一泡 + 四季手作茶果子两碟', '/imgs/seed/photos/tea-courtyard.jpg', '庭院限定 · 6.5折', '含独立临窗榻榻米席位 2.5 小时\\n雨天观苔体验尤佳，支持随时核销', 16800, 25800, 1, 1),
(5, 5, '针落黑胶吧 · 深夜爵士双杯经典特调券', '含手凿冰球烟熏古典/金汤力等经典酒单任选2杯', '/imgs/seed/photos/cocktail-vinyl.jpg', '今晚开售 · 限量40份', '19:30-01:30 可用\\n含黑胶点播权益1次，微醺不醉', 15800, 26800, 1, 1),
(6, 15, '樟林天幕营地 · 黄金时刻下午茶全包套票', '独立棉布天幕4小时 + 手冲咖啡野餐篮 + 炭烤小食', '/imgs/seed/photos/glamping-canopy.jpg', '周末预告 · 早鸟价', '周末及节假日通用，如遇降雨可免费改期\\n宠物友好草坪', 21800, 36800, 1, 1),
(7, 9, '纸间集书店 · 100元选书与阅读饮品代金券', '全馆独立画册、杂志与阅读区手冲饮品通用', '/imgs/seed/photos/bookstore-vinyl.jpg', '日常好价 · 到店礼遇', '全场图书画册与吧台饮品可叠加抵扣\\n每人限领购 1 张，长期有效', 7800, 10000, 0, 1),
(8, 11, '留白美术馆 · 当季双人看展联票含导览册', '含当季器物摄影展门票2张 + 限量凸版印刷书签2枚', '/imgs/seed/photos/hero-art-gallery.jpg', '展览通票 · 8折', '周二至周日 10:00-18:00 免预约入馆\\n凭核销二维码在前台领取实体票根', 12800, 16000, 0, 1);

INSERT INTO `tb_seckill_voucher` (`voucher_id`, `stock`, `init_stock`, `begin_time`, `end_time`) VALUES
(1, 27, 100, DATE_ADD(NOW(), INTERVAL -3 HOUR), DATE_ADD(NOW(), INTERVAL 48 HOUR)),
(2, 14, 60, DATE_ADD(NOW(), INTERVAL -2 HOUR), DATE_ADD(NOW(), INTERVAL 36 HOUR)),
(3, 9, 50, DATE_ADD(NOW(), INTERVAL -4 HOUR), DATE_ADD(NOW(), INTERVAL 24 HOUR)),
(4, 31, 80, DATE_ADD(NOW(), INTERVAL -1 HOUR), DATE_ADD(NOW(), INTERVAL 60 HOUR)),
(5, 40, 40, DATE_ADD(NOW(), INTERVAL 4 HOUR), DATE_ADD(NOW(), INTERVAL 72 HOUR)),
(6, 50, 50, DATE_ADD(NOW(), INTERVAL 8 HOUR), DATE_ADD(NOW(), INTERVAL 96 HOUR));

-- 6. 30 篇带真实像素宽高比的杂志感探店笔记（100% 本地高清实拍图，零几何占位图）
TRUNCATE TABLE `tb_blog`;
INSERT INTO `tb_blog` (`id`, `shop_id`, `user_id`, `title`, `images`, `cover_width`, `cover_height`, `content`, `tags`, `liked`, `comments`, `favorites`, `views`, `create_time`) VALUES
(1, 1, 1, '天目里梧桐影下的原木吧台，这杯水洗瑰夏有茉莉与白桃余韵', '/imgs/seed/photos/hero-coffee-bar.jpg,/imgs/seed/photos/osmanthus-coldbrew.jpg', 1376, 768, '秋分过后的杭州终于有了清透的阳光。十点钟推开隅光手冲的木门，整面落地窗外的竹影与蕨类正轻轻晃动。\n\n吧台选用了温润的洞石与白橡木拼接，咖啡师不疾不徐地温杯、称豆。今天点的是巴拿马波奎特产区的水洗瑰夏，前段是干净清扬的白色茉莉花香，温度降下来后浮现出成熟白桃与佛手柑的甜感，酸质像丝绸一样顺滑。\n\n建议挑工作日上午十一点前来，坐在靠庭院的角落翻几页书，连时间都会慢半拍。', '杭州探店,手冲咖啡,天目里,周末去哪儿', 342, 4, 186, 2840, DATE_SUB(NOW(), INTERVAL 180 HOUR)),
(2, 7, 3, '早上八点守在凤起路街角，只为这一口酥到掉渣的无花果挞与可颂', '/imgs/seed/photos/bakery-latte.jpg,/imgs/seed/photos/french-toast.webp', 896, 1200, '真正好的法式层酥，切开时能听见清脆悦耳的咔嚓声，内里却是湿润匀称的蜂窝气孔。\n\n麦浪层酥铺每天第一炉可颂八点准时出炉，隔着半条街都能闻到AOP发酵黄油焦糖化的香气。季节限定的焦糖无花果挞更是惊艳：底部杏仁奶油馅烤得恰到好处，新鲜无花果软糯清甜，配一杯油脂丰厚的燕麦澳白，整个早晨都被点亮了。', '手作烘焙,可颂控,杭州早餐,法式甜品', 418, 3, 254, 3510, DATE_SUB(NOW(), INTERVAL 174 HOUR)),
(3, 9, 2, '躲进天目里二楼的胡桃木书房，戴上耳机听一张七十年代爵士黑胶', '/imgs/seed/photos/bookstore-vinyl.jpg,/imgs/seed/photos/old-bookshop-print.jpg', 896, 1200, '一直觉得一座城市的气质，藏在它对待独立书店的方式里。\n\n纸间集的选书极具克制感，整墙胡桃木书架上陈列着建筑单行本、日本摄影画册与小众独立杂志。最迷人的是靠窗那张焦糖色中古皮椅，旁边放着黑胶唱机，下午三点的斜阳在洞石地面投下百叶窗的光影，坐下来就不想离开。', '独立书店,黑胶唱片,建筑美学,杭州漫游', 289, 3, 198, 2190, DATE_SUB(NOW(), INTERVAL 168 HOUR)),
(4, 3, 6, '蓝调时刻的琥珀烛光，果木炭烤战斧与橘酒是秋夜最高级的浪漫', '/imgs/seed/photos/hero-bistro-wine.jpg,/imgs/seed/photos/bistro-roast.webp,/imgs/seed/photos/pasta-cream.webp,/imgs/seed/photos/seabass-herb.webp', 1376, 768, '傍晚六点半，天色刚染上一层深邃的群青，琥珀小馆长桌上的黄铜烛台便一盏接一盏点亮了。\n\n主厨坚持用苹果木慢火炙烤干式熟成28天的眼肉牛排，焦脆外壳锁住了丰沛肉汁，只需一点马尔顿海盐就能激发浓郁奶香。搭配侍酒师推荐的卢瓦尔河谷小农橘酒，微酸杏脯风味刚好平衡油脂，氛围感拉满。', '杭州Bistro,约会餐厅,自然酒,战斧牛排', 512, 4, 329, 4620, DATE_SUB(NOW(), INTERVAL 162 HOUR)),
(5, 17, 5, '细雨天去梅灵北路看一方青苔院落，手捧温热青瓷喝一泡老白茶', '/imgs/seed/photos/tea-courtyard.jpg,/imgs/seed/photos/nitro-tea-bar.jpg', 896, 1200, '杭州最美的时刻，其实不是晴天挤满游人的断桥，而是微雨天躲进灵隐山脚的安静茶寮。\n\n听雨轩的院子里铺满了厚茸茸的青苔，雨水顺着屋檐滴落在青石水钵里。桌上是一套手作粉青釉茶器，温润如玉，三年陈寿眉煮出枣香与药香，佐两枚清甜不腻的绿豆茶果，紧绷了一整周的神经瞬间被抚平。', '新中式茶室,杭州雨天,宋式美学,周末慢生活', 376, 2, 241, 2980, DATE_SUB(NOW(), INTERVAL 156 HOUR)),
(6, 5, 4, '推开中山中路二楼暗门，手工冰球碰撞水晶杯的声音太治愈了', '/imgs/seed/photos/cocktail-vinyl.jpg,/imgs/seed/photos/wine-evening.webp', 1024, 1024, '没有临街招牌，顺着木楼梯走上二楼，推门便是温柔包裹耳膜的萨克斯风声。\n\n针落黑胶吧的胡桃木吧台打磨得极有质感，调酒师当面用冰锥雕琢透明方冰，橙皮油脂轻轻一拧喷在烟熏波本威士忌表面，苦甜平衡得恰到好处。点上一张 Bill Evans 的原盘，适合一个人发呆，也适合三两好友低声长谈。', '威士忌吧,黑胶聆听,杭州夜生活,特调鸡尾酒', 264, 2, 173, 1950, DATE_SUB(NOW(), INTERVAL 150 HOUR)),
(7, 15, 8, '距西湖25分钟车程的香樟河谷，在暮色灯串下煮一壶户外手冲', '/imgs/seed/photos/glamping-canopy.jpg,/imgs/seed/photos/sunset-paddleboard.jpg', 896, 1200, '不想开两小时高速去远郊，又渴望草木与泥土的气息，龙坞这片香樟林天幕营地几乎满足了我对周末微度假的全部想象。\n\n营地已经搭好了米白色棉布天幕与克米特帆布椅，珐琅壶在卡式炉上咕嘟冒着热气。傍晚五点半，暖黄钨丝营地灯亮起，山风吹过樟树叶沙沙作响，完全不用自带繁重装备就能躺平一整天。', '城市露营,龙坞茶镇,户外手冲,杭州周边游', 238, 2, 165, 1840, DATE_SUB(NOW(), INTERVAL 144 HOUR)),
(8, 11, 10, '老丝绸厂房改建的天光美术馆，在洞石与陶土器物间重拾安静', '/imgs/seed/photos/hero-art-gallery.jpg,/imgs/seed/photos/analog-darkroom.jpg', 1376, 768, '丝联166红砖厂房深处的留白美术馆，把空间减法做到了极致。\n\n保留了老厂房锯齿形采光天窗，自然漫射光均匀地落在粗粝混凝土墙与浅米色洞石展台上。本季展出的是三位青年陶艺家的柴烧花器，粗陶表面的火痕与落灰充满生命力，逛完还能在出口选一枚凸版印刷书签带回家。', '杭州看展,当代器物,丝联166,建筑空间', 315, 2, 212, 2460, DATE_SUB(NOW(), INTERVAL 138 HOUR)),
(9, 4, 11, '被整屋鲜花与绿植包围的玻璃房晚餐，奶油培根意面浓郁到舔盘', '/imgs/seed/photos/garden-table.webp,/imgs/seed/photos/pasta-cream.webp,/imgs/seed/photos/seabass-herb.webp', 750, 1000, '运河边远洋乐堤港藏着一间像秘密温室一样的花园西厨，推门就是满眼绿意与玫瑰花束。\n\n强烈推荐手工宽面配黑松露奶油菌菇酱，每根面条都挂满浓稠酱汁；香草烤海鲈鱼外皮焦脆，鱼肉嫩滑多汁。灯光柔和不刺眼，随手一拍都很有电影胶片感。', '花园餐厅,漂亮饭,运河美食,手工意面', 198, 1, 124, 1620, DATE_SUB(NOW(), INTERVAL 132 HOUR)),
(10, 4, 6, '肉食主义者的快乐夜晚：脆皮烤猪肘配酸椰菜，一口下去油脂爆香', '/imgs/seed/photos/bistro-roast.webp,/imgs/seed/photos/roast-goose.webp', 750, 1000, '降温的夜晚总想吃点扎实硬菜！经过低温慢煮再高温烤制的脆皮猪肘，表皮焦酥起泡，内里胶质满满却毫不油腻，搭配解腻的手工酸菜和黄芥末籽酱绝配。', '杭州西餐,聚餐推荐,肉食控', 176, 1, 98, 1430, DATE_SUB(NOW(), INTERVAL 126 HOUR)),
(11, 8, 3, '运河散步偶遇的栗子山丘甜品屋，现挤蒙布朗与法式焦糖吐司太幸福', '/imgs/seed/photos/french-toast.webp,/imgs/seed/photos/iced-milk-tea.webp', 750, 1000, '沿着京杭大运河一路走到拱宸桥东，被玻璃窗里透出的暖黄灯光吸引进来。\n\n店里只有四张小圆桌，布里欧修厚切吐司吸饱蛋奶液后用黄油慢煎出金黄脆壳，切开流心绵软，甜度克制得刚刚好。', '杭州甜品,大运河散步,下午茶地图', 209, 0, 132, 1710, DATE_SUB(NOW(), INTERVAL 120 HOUR)),
(12, 2, 12, '大兜路老墙根下的八平米铁皮屋，桂花乌龙冷萃装满了整个杭州秋天', '/imgs/seed/photos/osmanthus-coldbrew.jpg,/imgs/seed/photos/hero-coffee-bar.jpg', 896, 1200, '没有华丽装修，几张露营折叠椅摆在梧桐树下，邻里街坊牵着小狗路过都会停下来聊两句。金桂盛开的季节，用冷泡凤凰单丛与浓缩液摇出绵密泡沫，桂花香气直往鼻尖钻。', '社区咖啡馆,大兜路,秋日特调,宠物友好', 164, 0, 89, 1290, DATE_SUB(NOW(), INTERVAL 114 HOUR)),
(13, 6, 4, '拱宸桥西的临河晚风与十二个生啤酒头，酸啤爱好者的秘密据点', '/imgs/seed/photos/canal-craft-ipa.jpg,/imgs/seed/photos/cocktail-vinyl.jpg', 896, 1200, '坐在桥西直街临河的木窗边看漕运船只缓缓驶过，点一杯芭乐百香果古斯酸啤，微咸清爽的果香瞬间洗去白天的疲惫。', '精酿啤酒,拱宸桥夜景,微醺指南', 143, 0, 76, 1180, DATE_SUB(NOW(), INTERVAL 108 HOUR)),
(14, 10, 7, '北山街民国老宅后院的旧书与铜版画工坊，连地板吱呀声都很迷人', '/imgs/seed/photos/old-bookshop-print.jpg,/imgs/seed/photos/bookstore-vinyl.jpg', 896, 1200, '避开断桥人流往北山街深处走，穿过一道爬满常春藤的石门，二楼藏着许多七八十年代绝版画册与主理人亲手印制的藏书票。', '北山街,西湖秘境,旧书店,版画艺术', 187, 0, 115, 1520, DATE_SUB(NOW(), INTERVAL 102 HOUR)),
(15, 12, 10, '在凤凰山脚的红灯暗房里，亲手显影一张黑白银盐照片', '/imgs/seed/photos/analog-darkroom.jpg,/imgs/seed/photos/hero-art-gallery.jpg', 1024, 1024, '数码时代每秒钟都能连拍几十张照片，但在暗房红灯下看着相纸在显影液里一点点浮现出层次分明的银盐灰阶，那种心跳加速的感动无可替代。', '胶片摄影,手工暗房,凤凰山脚,小众体验', 152, 0, 94, 1240, DATE_SUB(NOW(), INTERVAL 96 HOUR)),
(16, 13, 2, '东信和创园三百平红砖买手仓：淘到一张山下达郎首版黑胶', '/imgs/seed/photos/vintage-vinyl-loft.jpg,/imgs/seed/photos/cocktail-vinyl.jpg', 896, 1200, '一进门就被两排六十年代丹麦柚木斗柜迷住了，往里走是按年代与流派仔细归档的几千张中古黑胶，试听台配备了马兰士功放，一待就是一下午。', '东信和创园,中古家具,黑胶淘碟,买手店', 221, 0, 148, 1890, DATE_SUB(NOW(), INTERVAL 90 HOUR)),
(17, 14, 5, '南山路二楼的亚麻与粗陶选品屋，每一只手捏马克杯都独一无二', '/imgs/seed/photos/tea-courtyard.jpg,/imgs/seed/photos/hero-art-gallery.jpg', 896, 1200, '阳光透过白色亚麻纱帘洒在长木桌上，柴烧粗陶的颗粒感握在掌心非常踏实，挑了一只灰釉咖啡杯当作给自己的秋日礼物。', '生活器物,手工陶器,南山路漫步', 168, 0, 106, 1360, DATE_SUB(NOW(), INTERVAL 84 HOUR)),
(18, 16, 8, '傍晚五点划着桨板追一场运河橘子海日落，零基础也能稳稳站立', '/imgs/seed/photos/sunset-paddleboard.jpg,/imgs/seed/photos/glamping-canopy.jpg', 896, 1200, '教练会先在岸边做十分钟平衡教学，还贴心帮忙用长焦镜头抓拍水面剪影。夕阳把整条河道染成琥珀色时，真的像划进油画里。', '日落桨板,户外运动,水上玩法,杭州日落', 195, 0, 129, 1650, DATE_SUB(NOW(), INTERVAL 78 HOUR)),
(19, 18, 11, '湖滨闹中取静的极简茶吧，氮气冷萃鸭屎香单丛泡沫比奶油还绵密', '/imgs/seed/photos/nitro-tea-bar.jpg,/imgs/seed/photos/tea-courtyard.jpg', 896, 1200, '用精酿氮气枪打出来的冰镇乌龙茶，入口是细密轻盈的气泡感与清冽兰花香，零糖零卡却回甘悠长，配一枚柚子造型和果子刚刚好。', '现代茶寮,冷萃茶,湖滨探店', 139, 0, 82, 1120, DATE_SUB(NOW(), INTERVAL 72 HOUR)),
(20, 19, 9, '颂钵泛音在房间里回荡的那一刻，肩颈和大脑像做了一场深呼吸', '/imgs/seed/photos/cedar-wellness-spa.jpg,/imgs/seed/photos/tea-courtyard.jpg', 896, 1200, '连续加班两周后来做60分钟雪松热石SPA，芳疗师手法沉稳精准，尾声的喜马拉雅颂钵音疗差点让我一秒入睡，醒来整个人轻盈通透。', '颂钵音疗,精油SPA,周末充电,身心松弛', 246, 0, 179, 2030, DATE_SUB(NOW(), INTERVAL 66 HOUR)),
(21, 20, 9, '全预约制一客一室的泰式草球热敷，结束那一碗温热桃胶太加分', '/imgs/seed/photos/iced-milk-tea.webp,/imgs/seed/photos/cedar-wellness-spa.jpg', 750, 1000, '温热的柠檬草与姜黄草药包一寸寸按压僵硬的背部经络，房间灯光与温度都调得极舒服，完全没有推销打扰，纯粹的放松时刻。', '草本热敷,远洋乐堤港,独处时光', 128, 0, 74, 1050, DATE_SUB(NOW(), INTERVAL 60 HOUR)),
(22, 1, 10, '二刷隅光手冲：雨天坐在廊下喝肯尼亚热手冲，酸甜明亮如红醋栗', '/imgs/seed/photos/hero-coffee-bar.jpg,/imgs/seed/photos/osmanthus-coldbrew.jpg', 1376, 768, '比起晴天的热闹，微雨天的隅光更显静谧。点了一支肯尼亚AA，热的时候是饱满的小番茄与乌梅汁风味，配刚烤好的海盐司康绝了。', '精品咖啡,手冲记录,杭州咖啡地图', 158, 0, 91, 1310, DATE_SUB(NOW(), INTERVAL 54 HOUR)),
(23, 3, 1, '琥珀小馆午市隐藏菜单：慢炖牛脸肉配酸种面包，幸福感溢出来', '/imgs/seed/photos/pasta-cream.webp,/imgs/seed/photos/wine-evening.webp', 750, 1000, '很多人只知道他家晚市烛光浪漫，其实周末午市阳光洒在亚麻桌布上也超美！红酒慢炖六小时的和牛脸肉用叉子轻轻一拨就化开。', 'Brunch推荐,嘉里中心,法式小馆', 214, 0, 137, 1780, DATE_SUB(NOW(), INTERVAL 48 HOUR)),
(24, 7, 5, '把麦浪家的开心果树莓丹麦酥带去西湖长椅野餐，路人频频回头问店名', '/imgs/seed/photos/bakery-latte.jpg,/imgs/seed/photos/french-toast.webp', 896, 1200, '西西里翠绿开心果酱浓郁醇厚，中间夹着酸甜树莓果茸中和甜度，酥皮层层分明，配一壶自带的冷泡白牡丹茶就是神仙野餐。', '西湖野餐,丹麦酥,开心果脑袋', 183, 0, 118, 1490, DATE_SUB(NOW(), INTERVAL 42 HOUR)),
(25, 9, 1, '在纸间集翻完这本《北欧住宅建筑光影》，顺手用代金券带走了它', '/imgs/seed/photos/old-bookshop-print.jpg,/imgs/seed/photos/bookstore-vinyl.jpg', 896, 1200, '店里的选书人眼光太毒了，每本书旁边都有手写推荐小卡片，真诚而有温度。用角落好价领的百元券抵扣下来非常划算。', '书单分享,独立书店,纸质书之美', 147, 0, 88, 1210, DATE_SUB(NOW(), INTERVAL 36 HOUR)),
(26, 11, 7, '留白美术馆新展速递：那些不完美的粗陶裂纹里藏着侘寂之美', '/imgs/seed/photos/hero-art-gallery.jpg,/imgs/seed/photos/analog-darkroom.jpg', 1376, 768, '工作日下午展厅人很少，阳光刚好在三点钟斜切过中央展台，陶罐的影子拉得很长。静静看一个小时展比刷半天手机充实太多。', '周末看展,侘寂美学,器物展', 172, 0, 109, 1410, DATE_SUB(NOW(), INTERVAL 30 HOUR)),
(27, 5, 6, '周五晚上的微醺仪式感：在针落听着 Chet Baker 喝一杯尼格罗尼', '/imgs/seed/photos/cocktail-vinyl.jpg,/imgs/seed/photos/vintage-vinyl-loft.jpg', 1024, 1024, '金酒的杜松子香气与金巴利的微苦在舌尖缓缓散开，模拟味十足的黑胶底噪让整个夜晚都变得温柔起来。', '周五微醺,尼格罗尼,爵士黑胶', 136, 0, 79, 1140, DATE_SUB(NOW(), INTERVAL 24 HOUR)),
(28, 17, 3, '带外地朋友来杭州必去的私藏茶院，比景区清静一百倍', '/imgs/seed/photos/tea-courtyard.jpg,/imgs/seed/photos/nitro-tea-bar.jpg', 896, 1200, '每次有朋友来杭州玩，不想带他们去人挤人的河坊街，就约在听雨轩喝半日茶。院子里的鸡爪槭叶尖刚泛红，随手拍都是东方庭院大片。', '杭州待客,私藏好店,庭院喝茶', 205, 0, 142, 1690, DATE_SUB(NOW(), INTERVAL 18 HOUR)),
(29, 4, 2, '远洋乐堤港聚餐盲选不出错：炭烤黑虎虾与香草鲈鱼鲜香入味', '/imgs/seed/photos/seabass-herb.webp,/imgs/seed/photos/roast-goose.webp,/imgs/seed/photos/garden-table.webp', 750, 1000, '四个人点了满满一桌菜完全没踩雷，尤其是秘制青酱烤鲈鱼，外焦里嫩几乎没有小刺，配冰镇葡萄柚气泡水清爽解腻。', '朋友聚餐,拱墅美食,花园西餐', 161, 0, 93, 1340, DATE_SUB(NOW(), INTERVAL 12 HOUR)),
(30, 15, 12, '秋高气爽的龙坞溪畔，带着狗狗在香樟树下追了一下午飞盘', '/imgs/seed/photos/glamping-canopy.jpg,/imgs/seed/photos/sunset-paddleboard.jpg', 896, 1200, '草坪修剪得非常干净平整，对毛孩子超级友好！营地还贴心准备了宠物饮水碗，夕阳西下时亮起灯串的瞬间太浪漫了。', '携宠露营,狗狗友好,杭州秋游', 179, 0, 112, 1470, DATE_SUB(NOW(), INTERVAL 6 HOUR));

-- 7. 两级评论树互动种子数据
TRUNCATE TABLE `tb_blog_comments`;
INSERT INTO `tb_blog_comments` (`id`, `user_id`, `blog_id`, `parent_id`, `answer_id`, `content`, `liked`, `status`, `create_time`) VALUES
(1, 2, 1, 0, 0, '上周三上午刚去过！靠院子那扇落地窗光线绝了，瑰夏冷下来以后的白桃甜感真的很明显。', 28, 0, DATE_SUB(NOW(), INTERVAL 60 HOUR)),
(2, 1, 1, 1, 1, '知音！他家最近还新上了一支哥伦比亚粉波旁，下次可以试试～', 12, 0, DATE_SUB(NOW(), INTERVAL 58 HOUR)),
(3, 5, 1, 1, 2, '记在小本本上了，这周末就去打卡！', 6, 0, DATE_SUB(NOW(), INTERVAL 56 HOUR)),
(4, 3, 1, 0, 0, '配的海盐司康也是他们自己每天现烤的，抹凝脂奶油超香。', 19, 0, DATE_SUB(NOW(), INTERVAL 54 HOUR)),
(5, 1, 2, 0, 0, '隔着屏幕都闻到黄油香了！请问无花果挞一般几点前去还能买到呀？', 22, 0, DATE_SUB(NOW(), INTERVAL 52 HOUR)),
(6, 3, 2, 5, 5, '无花果挞上午十点半出第一批，下午两点前基本都还有的！', 15, 0, DATE_SUB(NOW(), INTERVAL 50 HOUR)),
(7, 11, 2, 0, 0, '他家的开心果丹麦酥也是一生推，酥皮完全不腻。', 14, 0, DATE_SUB(NOW(), INTERVAL 48 HOUR)),
(8, 7, 3, 0, 0, '纸间集的建筑画册选品在杭州真的独一份，店员也很温柔从不打扰。', 31, 0, DATE_SUB(NOW(), INTERVAL 46 HOUR)),
(9, 2, 3, 8, 8, '是的，而且试听角的耳机音质维护得很好，细节满分。', 9, 0, DATE_SUB(NOW(), INTERVAL 44 HOUR)),
(10, 4, 3, 0, 0, '那张中古皮椅坐感一流，上次听完一整张坂本龙一才舍得走。', 17, 0, DATE_SUB(NOW(), INTERVAL 42 HOUR)),
(11, 1, 4, 0, 0, '刚在限时好价抢到了他家的双人战斧套餐券，准备周五纪念日去！', 36, 0, DATE_SUB(NOW(), INTERVAL 40 HOUR)),
(12, 6, 4, 11, 11, '太会抢了！记得提前打电话约靠露台烛光的位置，出片绝美。', 18, 0, DATE_SUB(NOW(), INTERVAL 38 HOUR)),
(13, 10, 4, 11, 12, '求问自然酒单里有偏果香微甜一点的款吗？', 5, 0, DATE_SUB(NOW(), INTERVAL 36 HOUR)),
(14, 6, 4, 11, 13, '有一支阿尔萨斯的琼瑶浆橘酒，荔枝与玫瑰香气特别讨喜！', 11, 0, DATE_SUB(NOW(), INTERVAL 34 HOUR)),
(15, 9, 5, 0, 0, '雨天看青苔真的太有京都庭院的静谧感了，准备约闺蜜去坐一下午。', 24, 0, DATE_SUB(NOW(), INTERVAL 32 HOUR)),
(16, 5, 5, 15, 15, '穿素色棉麻衣服去拍照特别好看，院子里还有一只很乖的三花猫。', 13, 0, DATE_SUB(NOW(), INTERVAL 30 HOUR)),
(17, 2, 6, 0, 0, '手凿透明冰球融化极慢，喝到最后一口风味都不会被水稀释。', 20, 0, DATE_SUB(NOW(), INTERVAL 28 HOUR)),
(18, 4, 6, 17, 17, '懂行！老板对冰块和唱针的执念都很深哈哈。', 8, 0, DATE_SUB(NOW(), INTERVAL 26 HOUR)),
(19, 12, 7, 0, 0, '不用自己搬天幕和桌椅真的拯救懒人，龙坞现在的空气全是桂花和茶香。', 16, 0, DATE_SUB(NOW(), INTERVAL 24 HOUR)),
(20, 8, 7, 19, 19, '傍晚稍微有点凉，去的话记得带一件薄针织开衫～', 7, 0, DATE_SUB(NOW(), INTERVAL 22 HOUR)),
(21, 5, 8, 0, 0, '柴烧器物的落灰釉面太迷人了，天光打下来像凝固的山水。', 21, 0, DATE_SUB(NOW(), INTERVAL 20 HOUR)),
(22, 10, 8, 21, 21, '现场看肌理更震撼，出口那枚凸版书签也很值得收藏。', 10, 0, DATE_SUB(NOW(), INTERVAL 18 HOUR)),
(23, 3, 9, 0, 0, '黑松露奶油宽面每次必点！花园位白天和晚上完全是两种浪漫。', 14, 0, DATE_SUB(NOW(), INTERVAL 16 HOUR)),
(24, 1, 10, 0, 0, '这脆皮猪肘色泽太犯规了，深夜看馋得不行。', 11, 0, DATE_SUB(NOW(), INTERVAL 14 HOUR));

-- 8. 创作者互相关注图谱
TRUNCATE TABLE `tb_follow`;
INSERT INTO `tb_follow` (`user_id`, `follow_user_id`) VALUES
(1, 2),
(1, 3),
(1, 4),
(1, 5),
(1, 6),
(1, 10),
(2, 1),
(2, 3),
(2, 5),
(2, 7),
(2, 10),
(3, 1),
(3, 2),
(3, 5),
(3, 11),
(4, 1),
(4, 2),
(4, 6),
(4, 7),
(5, 1),
(5, 2),
(5, 3),
(5, 9),
(5, 10),
(6, 1),
(6, 3),
(6, 4),
(10, 1),
(10, 2),
(10, 5),
(10, 8);

SET FOREIGN_KEY_CHECKS = 1;
