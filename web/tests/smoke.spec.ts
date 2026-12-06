import { expect, test, type Page } from '@playwright/test'

const isLiveBackend = process.env.E2E_LIVE === '1'

const now = Date.now()

const mockTypes = [
  { id: '1', name: '精品咖啡', icon: '/imgs/seed/types/type-1.svg', sort: 1 },
  { id: '2', name: 'Bistro 料理', icon: '/imgs/seed/types/type-2.svg', sort: 2 },
  { id: '3', name: '特调酒馆', icon: '/imgs/seed/types/type-3.svg', sort: 3 },
  { id: '4', name: '手作烘焙', icon: '/imgs/seed/types/type-4.svg', sort: 4 },
  { id: '5', name: '独立书店', icon: '/imgs/seed/types/type-5.svg', sort: 5 },
]

const mockShops = [
  {
    id: '1',
    name: '隅光手冲咖啡馆 · Roastery',
    typeId: '1',
    cover: '/imgs/seed/photos/hero-coffee-bar.webp',
    images:
      '/imgs/seed/photos/hero-coffee-bar.webp,/imgs/seed/photos/pour-over-kettle.webp,/imgs/seed/photos/osmanthus-coldbrew.webp',
    tags: '单一产地手冲,庭院阳光,自家烘焙',
    intro: '藏在天目里梧桐影下的原木吧台，每日供应三支埃塞与巴拿马微批次浅烘手冲。',
    phone: '0571-86012011',
    city: '杭州',
    area: '天目里',
    address: '西湖区天目山路398号1号楼沿街庭院',
    x: 120.09882,
    y: 30.26845,
    avgPrice: 58,
    sold: 4620,
    comments: 418,
    score: 49,
    openHours: '08:30-20:00',
    featured: true,
    isFavorite: false,
    viewCount: 1280,
  },
  {
    id: '3',
    name: '琥珀小馆 Bistro Ambre',
    typeId: '2',
    cover: '/imgs/seed/photos/hero-bistro-wine.webp',
    images:
      '/imgs/seed/photos/hero-bistro-wine.webp,/imgs/seed/photos/bistro-roast.webp,/imgs/seed/photos/pasta-cream.webp',
    tags: '炭火熟成牛排,自然酒单,露台烛光',
    intro: '主理人从里昂归来后创立的季节小酒馆，以果木炭烤战斧与百款小农自然酒闻名。',
    phone: '0571-86012013',
    city: '杭州',
    area: '湖滨/嘉里中心',
    address: '拱墅区延安路385号嘉里中心内街1F',
    x: 120.16342,
    y: 30.26185,
    avgPrice: 268,
    sold: 5890,
    comments: 612,
    score: 49,
    openHours: '11:30-23:00',
    featured: true,
    isFavorite: true,
    viewCount: 2140,
  },
  {
    id: '24',
    name: '河畔暮光餐酒馆 Quai du Soir',
    typeId: '2',
    cover: '/imgs/seed/photos/canal-night-bistro.webp',
    images: '/imgs/seed/photos/canal-night-bistro.webp,/imgs/seed/photos/wine-evening.webp',
    tags: '运河夜景,法式油封鸭,橘酒搭配',
    intro: '藏在老粮仓二层的临河餐酒馆，拱形窗框住整条运河夜色。',
    phone: '0571-86012034',
    city: '杭州',
    area: '大兜路/运河',
    address: '拱墅区富义仓遗址公园内6号楼',
    x: 120.15126,
    y: 30.29842,
    avgPrice: 238,
    sold: 3410,
    comments: 356,
    score: 49,
    openHours: '17:00-23:30',
    featured: true,
    isFavorite: false,
    viewCount: 980,
  },
]

const mockVouchers = [
  {
    id: '1',
    shopId: '1',
    title: '隅光手冲 · 双杯微批次品鉴礼遇券',
    subTitle: '含巴拿马瑰夏/埃塞日晒任选2杯 + 手作司康1份',
    cover: '/imgs/seed/photos/hero-coffee-bar.webp',
    tag: '主理人首发 · 5.8折',
    rules: '周一至周日 09:00-19:30 可用',
    payValue: 6800,
    actualValue: 11800,
    type: 1,
    status: 1,
    stock: 27,
    initStock: 100,
    beginTime: new Date(now - 2 * 3600_000).toISOString(),
    endTime: new Date(now + 24 * 3600_000).toISOString(),
    shopName: '隅光手冲咖啡馆 · Roastery',
    shopArea: '天目里',
  },
  {
    id: '6',
    shopId: '5',
    title: '针落黑胶吧 · 深夜爵士双杯经典特调券',
    subTitle: '含手凿冰球烟熏古典/金汤力等经典酒单任选2杯',
    cover: '/imgs/seed/photos/jazz-whisky-lounge.webp',
    tag: '今晚开售 · 限量40份',
    rules: '19:30-01:30 可用',
    payValue: 15800,
    actualValue: 26800,
    type: 1,
    status: 1,
    stock: 40,
    initStock: 40,
    beginTime: new Date(now + 3 * 3600_000).toISOString(),
    endTime: new Date(now + 48 * 3600_000).toISOString(),
    shopName: '针落黑胶威士忌吧 Needle & Oak',
    shopArea: '南宋御街',
  },
  {
    id: '11',
    shopId: '13',
    title: '回声黑胶买手仓 · 中古黑胶200元抵用黑金券',
    subTitle: '全场日版 CityPop / 爵士首版唱片通用',
    cover: '/imgs/seed/photos/record-select-shop.webp',
    tag: '往期返场 · 已结束',
    rules: '本场活动已结束',
    payValue: 12800,
    actualValue: 20000,
    type: 1,
    status: 1,
    stock: 0,
    initStock: 60,
    beginTime: new Date(now - 72 * 3600_000).toISOString(),
    endTime: new Date(now - 4 * 3600_000).toISOString(),
    shopName: '回声黑胶与中古买手仓 Echo Archive',
    shopArea: '东信和创园',
  },
]

const mockBlogs = [
  {
    id: '1',
    shopId: '1',
    userId: '1',
    icon: '/imgs/seed/avatars/avatar-1.svg',
    name: '林知夏',
    isLike: false,
    isFavorite: false,
    shopName: '隅光手冲咖啡馆 · Roastery',
    shopArea: '天目里',
    title: '天目里梧桐影下的原木吧台，这杯水洗瑰夏有茉莉与白桃余韵',
    images: '/imgs/seed/photos/hero-coffee-bar.webp,/imgs/seed/photos/pour-over-kettle.webp',
    coverWidth: 1376,
    coverHeight: 768,
    content: '秋分过后的杭州终于有了清透的阳光，推开隅光手冲的木门，吧台温润如画。',
    tags: '杭州探店,手冲咖啡,天目里',
    liked: 342,
    comments: 4,
    favorites: 186,
    views: 2840,
    createTime: new Date(now - 6 * 3600_000).toISOString(),
  },
  {
    id: '2',
    shopId: '7',
    userId: '3',
    icon: '/imgs/seed/avatars/avatar-3.svg',
    name: '苏晚晴',
    isLike: true,
    isFavorite: true,
    shopName: '麦浪与黄油层酥铺 Maison Levain',
    shopArea: '武林路',
    title: '早上八点守在凤起路街角，只为这一口酥到掉渣的无花果挞与可颂',
    images: '/imgs/seed/photos/bakery-latte.webp,/imgs/seed/photos/matcha-tart-plate.webp',
    coverWidth: 896,
    coverHeight: 1200,
    content: '真正好的法式层酥，切开时能听见清脆悦耳的咔嚓声，内里湿润匀称。',
    tags: '手作烘焙,可颂控,杭州早餐',
    liked: 418,
    comments: 3,
    favorites: 254,
    views: 3510,
    createTime: new Date(now - 10 * 3600_000).toISOString(),
  },
  {
    id: '9',
    shopId: '24',
    userId: '14',
    icon: '/imgs/seed/avatars/avatar-14.svg',
    name: '谢明棠',
    isLike: false,
    isFavorite: false,
    shopName: '河畔暮光餐酒馆 Quai du Soir',
    shopArea: '大兜路/运河',
    title: '在富义仓运河拱窗旁点起黄铜长蜡烛，这一顿法式油封鸭配橘酒值回票价',
    images: '/imgs/seed/photos/canal-night-bistro.webp,/imgs/seed/photos/wine-evening.webp',
    coverWidth: 1376,
    coverHeight: 768,
    content: '傍晚七点走进富义仓老粮仓二楼，拱形石窗外正是京杭大运河的蓝调夜色。',
    tags: '运河美食,杭州Bistro,自然酒',
    liked: 392,
    comments: 3,
    favorites: 268,
    views: 3120,
    createTime: new Date(now - 4 * 3600_000).toISOString(),
  },
  {
    id: '20',
    shopId: '22',
    userId: '1',
    icon: '/imgs/seed/avatars/avatar-1.svg',
    name: '林知夏',
    isLike: false,
    isFavorite: false,
    shopName: '梧桐阳露台咖啡 Sycamore Terrace',
    shopArea: '北山街/西湖',
    title: '北山街梧桐露台的早午餐时光：无花果瑞可塔酸种吐司配浓缩汤力',
    images: '/imgs/seed/photos/westlake-brunch-terrace.webp,/imgs/seed/photos/osmanthus-coldbrew.webp',
    coverWidth: 896,
    coverHeight: 1200,
    content: '周末上午九点半的北山街还没有喧嚣车流，阳光穿过法国梧桐叶洒在石桌上。',
    tags: '西湖早午餐,北山街,酸种吐司',
    liked: 386,
    comments: 3,
    favorites: 264,
    views: 3290,
    createTime: new Date(now - 2 * 3600_000).toISOString(),
  },
]

const mockNotifications = [
  {
    id: '1',
    userId: '1',
    actorId: '2',
    type: 2,
    targetType: 1,
    targetId: '1',
    content: '靠院子那扇落地窗光线绝了，瑰夏白桃甜感很明显！',
    isRead: 0,
    createTime: new Date(now - 3600_000).toISOString(),
    actorNickName: '周予安',
    actorIcon: '/imgs/seed/avatars/avatar-2.svg',
    targetTitle: mockBlogs[0].title,
    targetCover: '/imgs/seed/photos/hero-coffee-bar.webp',
  },
  {
    id: '2',
    userId: '1',
    actorId: '3',
    type: 3,
    targetType: 3,
    targetId: '3',
    content: '关注了你',
    isRead: 0,
    createTime: new Date(now - 7200_000).toISOString(),
    actorNickName: '苏晚晴',
    actorIcon: '/imgs/seed/avatars/avatar-3.svg',
  },
]

const mockOrders = [
  {
    id: '9001001',
    userId: '1',
    voucherId: '1',
    shopId: '1',
    payType: 3,
    status: 2,
    createTime: new Date(now - 3600_000).toISOString(),
    payTime: new Date(now - 3500_000).toISOString(),
    voucherTitle: '隅光手冲 · 双杯微批次品鉴礼遇券',
    voucherSubTitle: '含巴拿马瑰夏/埃塞日晒任选2杯 + 手作司康1份',
    voucherCover: '/imgs/seed/photos/hero-coffee-bar.webp',
    voucherTag: '主理人首发 · 5.8折',
    payValue: 6800,
    actualValue: 11800,
    voucherType: 1,
    shopName: '隅光手冲咖啡馆 · Roastery',
    shopArea: '天目里',
    shopAddress: '西湖区天目山路398号1号楼沿街庭院',
    verifyCode: '8F2A91C4',
  },
]

async function installApiMocks(page: Page) {
  let loggedIn = false
  let unreadCount = 2

  await page.route('**/api/**', async (route) => {
    const req = route.request()
    const url = new URL(req.url())
    const path = url.pathname.replace(/^\/api/, '')
    const method = req.method()

    const ok = (data: unknown, total?: number) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data, ...(total !== undefined ? { total } : {}) }),
      })

    if (path === '/system/now') {
      return ok({ epochMillis: Date.now(), isoTime: new Date().toISOString() })
    }
    if (path === '/home') {
      return ok({
        banners: [
          {
            id: '1',
            title: '秋日街角咖啡漫游地图',
            subTitle: '走访杭州 10 间阳光穿过梧桐叶的独立烘焙吧台。',
            tag: 'ISSUE 01 · 城市寻味企划',
            image: '/imgs/seed/photos/hero-coffee-bar.webp',
            targetType: 'shop',
            targetId: '1',
            sort: 1,
            status: 1,
          },
          {
            id: '2',
            title: '暮色烛光与自然酒微醺季',
            subTitle: '主理人限定双人炭火熟成赏味券今日整点限量发售。',
            tag: 'LIVE DROPS · 限时好价专场',
            image: '/imgs/seed/photos/canal-night-bistro.webp',
            targetType: 'drops',
            targetId: '2',
            sort: 2,
            status: 1,
          },
        ],
        types: mockTypes,
        liveDrops: [mockVouchers[0]],
        featuredShops: mockShops,
        hotBlogs: mockBlogs,
        todayUv: 1842,
        serverNowMillis: Date.now(),
      })
    }
    if (path === '/shop-type/list') return ok(mockTypes)
    if (path === '/shop/of/type' || path === '/shop/within') return ok(mockShops)
    if (path.startsWith('/shop/')) {
      const id = path.split('/').pop()
      return ok(mockShops.find((s) => s.id === id) || mockShops[0])
    }
    if (path === '/voucher/drops') {
      const state = url.searchParams.get('state') || 'live'
      if (state === 'upcoming') return ok([mockVouchers[1]])
      if (state === 'ended') return ok([mockVouchers[2]])
      return ok([mockVouchers[0]])
    }
    if (path.startsWith('/voucher/list/')) return ok([mockVouchers[0]])
    if (path === '/blog/hot') return ok(mockBlogs)
    if (path === '/blog/of/shop' || path === '/blog/of/user' || path === '/blog/of/me') {
      return ok(mockBlogs, mockBlogs.length)
    }
    if (path === '/blog/of/follow') return ok({ list: mockBlogs, minTime: now, offset: 1 })
    if (path.startsWith('/blog/likes/')) {
      return ok([{ id: '2', nickName: '周予安', icon: '/imgs/seed/avatars/avatar-2.svg' }])
    }
    if (/^\/blog\/\d+$/.test(path)) {
      const id = path.split('/').pop()
      return ok(mockBlogs.find((b) => b.id === id) || mockBlogs[0])
    }
    if (path.startsWith('/blog-comments/of/')) {
      return ok(
        [
          {
            id: '1',
            userId: '2',
            blogId: '1',
            parentId: '0',
            answerId: '0',
            content: '靠院子那扇落地窗光线绝了，瑰夏白桃甜感很明显！',
            liked: 28,
            nickName: '周予安',
            icon: '/imgs/seed/avatars/avatar-2.svg',
            isLike: false,
            replyCount: 0,
            replies: [],
            createTime: new Date(now - 3600_000).toISOString(),
          },
        ],
        1
      )
    }
    if (path === '/user/login' && method === 'POST') {
      loggedIn = true
      return ok('mock-jwt-token-corner-2026')
    }
    if (path === '/user/me') {
      if (!loggedIn && !req.headers()['authorization']) {
        return route.fulfill({ status: 401, contentType: 'application/json', body: '{}' })
      }
      return ok({ id: '1', nickName: '林知夏', icon: '/imgs/seed/avatars/avatar-1.svg' })
    }
    if (path === '/user/info/1') {
      return ok({
        userId: '1',
        city: '杭州',
        introduce: '城市角落漫游者，偏爱浅烘手冲与傍晚的自然酒馆。',
        fans: 14,
        followee: 10,
        gender: true,
        credits: 320,
        level: true,
      })
    }
    if (path === '/user/dashboard') {
      return ok({
        blogCount: 4,
        totalLikes: 980,
        totalFavorites: 620,
        totalViews: 9400,
        credits: 320,
        consecutiveSignDays: 5,
        monthSignDays: 12,
        fans: 14,
        followee: 10,
      })
    }
    if (path === '/user/sign/status') {
      return ok({
        signedToday: false,
        consecutiveDays: 5,
        monthTotalDays: 12,
        year: 2026,
        month: 12,
        daysInMonth: 31,
        signedDays: [1, 2, 3, 4, 5],
      })
    }
    if (path === '/favorite/mine') {
      const targetType = url.searchParams.get('targetType')
      return targetType === '1'
        ? ok(mockShops, mockShops.length)
        : ok(mockBlogs, mockBlogs.length)
    }
    if (path === '/favorite/check') return ok(false)
    if (path === '/follow/or/not/1' || path.startsWith('/follow/or/not/')) return ok(false)
    if (path === '/voucher-order/mine') return ok(mockOrders, mockOrders.length)
    if (path === '/notification/unread-count') return ok(unreadCount)
    if (path === '/notification/list') return ok(mockNotifications, mockNotifications.length)
    if (path === '/notification/read-all' && method === 'PUT') {
      unreadCount = 0
      return ok(null)
    }
    if (path.startsWith('/notification/read/') && method === 'PUT') {
      unreadCount = Math.max(0, unreadCount - 1)
      return ok(null)
    }
    if (path === '/search/hot') return ok(['天目里', '手冲咖啡', 'Bistro', '黑胶'])
    if (path === '/search') {
      return ok({
        keyword: url.searchParams.get('q') || '',
        type: 'all',
        shops: mockShops,
        blogs: mockBlogs,
        users: [{ id: '1', nickName: '林知夏', icon: '/imgs/seed/avatars/avatar-1.svg' }],
        shopTotal: mockShops.length,
        blogTotal: mockBlogs.length,
        userTotal: 1,
      })
    }
    return ok([])
  })
}

async function assertPageHealth(page: Page, routeLabel: string) {
  // Wait for network idle & images to settle
  await page.waitForLoadState('networkidle').catch(() => {})
  await page.waitForTimeout(450)

  // Check zero horizontal overflow
  const overflow = await page.evaluate(() => ({
    scrollWidth: document.documentElement.scrollWidth,
    innerWidth: window.innerWidth,
  }))
  expect(
    overflow.scrollWidth,
    `[${routeLabel}] horizontal overflow detected: scrollWidth=${overflow.scrollWidth} > innerWidth=${overflow.innerWidth}`
  ).toBeLessThanOrEqual(overflow.innerWidth + 1)

  // Ensure every rendered visible <img> actually loaded from local Nginx /imgs/seed/ with naturalWidth > 0
  const brokenImages = await page.evaluate(async () => {
    const imgs = Array.from(document.querySelectorAll('img'))
    for (const img of imgs) {
      if (img.loading === 'lazy') {
        img.scrollIntoView({ behavior: 'instant', block: 'center' })
      }
    }
    await new Promise((r) => setTimeout(r, 350))
    const broken: string[] = []
    for (const img of imgs) {
      const rect = img.getBoundingClientRect()
      if (rect.width === 0 && rect.height === 0) continue
      if (!img.complete || img.naturalWidth === 0) {
        broken.push(img.getAttribute('src') || '(empty)')
      }
    }
    return broken
  })
  expect(brokenImages, `[${routeLabel}] broken images found`).toEqual([])
}

test.describe('城隅 · CORNER 阶段四全链路冒烟回归', () => {
  test('核心页面、双模式切换、弹层与登录/通知/订单闭环', async ({ page }, testInfo) => {
    const consoleErrors: string[] = []
    const pageErrors: string[] = []
    page.on('console', (msg) => {
      if (msg.type() === 'error') {
        consoleErrors.push(msg.text())
      }
    })
    page.on('pageerror', (err) => {
      pageErrors.push(err.message)
    })

    if (!isLiveBackend) {
      await installApiMocks(page)
    }

    const isMobile = testInfo.project.name.includes('mobile')

    // 1. 首页 /
    await page.goto('/')
    await expect(page.getByText('城隅').first()).toBeVisible()
    await expect(page.getByText('隅光手冲咖啡馆').first()).toBeVisible()
    await assertPageHealth(page, `${testInfo.project.name} /`)

    // 验证浅/暗色主题切换无报错
    const themeToggle = page.locator(
      'button[aria-label="切换至暗夜模式"], button[aria-label="切换至浅色模式"]'
    )
    await themeToggle.click()
    await expect(page.locator('html')).toHaveClass(/dark/)
    await assertPageHealth(page, `${testInfo.project.name} / (dark)`)
    await themeToggle.click()
    await expect(page.locator('html')).not.toHaveClass(/dark/)

    // 2. 发现瀑布流 /discover + 点击卡片触发笔记详情弹层/路由
    await page.goto('/discover')
    await expect(page.getByText('天目里梧桐影下的原木吧台').first()).toBeVisible()
    await assertPageHealth(page, `${testInfo.project.name} /discover`)

    await page.getByText('天目里梧桐影下的原木吧台').first().click()
    await expect(page).toHaveURL(/\/blog\/1/)
    await expect(page.getByText('靠院子那扇落地窗光线绝了').first()).toBeVisible()
    await assertPageHealth(page, `${testInfo.project.name} /blog/1 modal`)

    // 3. 商户详情 /shop/1
    await page.goto('/shop/1')
    await expect(page.getByText('隅光手冲咖啡馆').first()).toBeVisible()
    await expect(page.getByText('西湖区天目山路398号1号楼沿街庭院').first()).toBeVisible()
    await assertPageHealth(page, `${testInfo.project.name} /shop/1`)

    // 4. 附近双模探索 /nearby
    await page.goto('/nearby')
    await expect(page.getByText('杭州街区双模探索图').first()).toBeVisible()
    await expect(page.getByText('隅光手冲咖啡馆').first()).toBeVisible()
    await assertPageHealth(page, `${testInfo.project.name} /nearby`)

    // 5. 限时好价 Drops 日历 /drops
    await page.goto('/drops')
    await expect(page.getByText('隅光手冲 · 双杯微批次品鉴礼遇券').first()).toBeVisible()
    await assertPageHealth(page, `${testInfo.project.name} /drops`)

    // 6. 演示账号登录 -> O5 互动消息通知抽屉 -> 个人中心 /me -> 我的订单 /me/orders
    await page.goto('/')
    await page.getByRole('button', { name: '登录' }).click()
    await page.getByRole('button', { name: '一键填入账号密码' }).click()
    await page.getByRole('button', { name: '立即登录' }).click()
    await expect(page.locator('button[aria-label="打开互动消息通知"]')).toBeVisible()

    // 打开 O5 互动消息抽屉并验证未读消息展示
    await page.locator('button[aria-label="打开互动消息通知"]').click()
    await expect(page.getByText('互动消息').first()).toBeVisible()
    await expect(page.getByText('周予安').first()).toBeVisible()
    await page.locator('button[aria-label="关闭抽屉"]').click()

    // 个人中心 /me
    await page.goto('/me')
    await expect(page.locator('main').getByText('林知夏').first()).toBeVisible()
    await assertPageHealth(page, `${testInfo.project.name} /me`)

    // 我的订单与电子券包 /me/orders
    await page.goto('/me/orders')
    await expect(page.getByText('隅光手冲 · 双杯微批次品鉴礼遇券').first()).toBeVisible()
    await assertPageHealth(page, `${testInfo.project.name} /me/orders`)

    // 7. 404 页面
    await page.goto('/corner-not-found-404')
    await expect(page.getByText('迷失在城市街角')).toBeVisible()
    await assertPageHealth(page, `${testInfo.project.name} /404`)

    // 确认移动端底部 5 Tab 可见，桌面端主导航可见
    if (isMobile) {
      await expect(page.locator('nav').last()).toBeVisible()
    } else {
      await expect(page.locator('nav[aria-label="主导航"]')).toBeVisible()
    }

    expect(pageErrors, 'Zero uncaught page errors expected').toEqual([])
    expect(consoleErrors, 'Zero console errors expected').toEqual([])
  })
})
