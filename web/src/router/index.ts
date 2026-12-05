import { createRouter, createWebHistory } from 'vue-router'

export const router = createRouter({
  history: createWebHistory(),
  scrollBehavior(_to, _from, savedPosition) {
    if (savedPosition) return savedPosition
    return { top: 0 }
  },
  routes: [
    {
      path: '/',
      name: 'home',
      component: () => import('@/pages/HomePage.vue'),
    },
    {
      path: '/discover',
      name: 'discover',
      component: () => import('@/pages/DiscoverPage.vue'),
    },
    {
      path: '/nearby',
      name: 'nearby',
      component: () => import('@/pages/NearbyPage.vue'),
    },
    {
      path: '/drops',
      name: 'drops',
      component: () => import('@/pages/DropsPage.vue'),
    },
    {
      path: '/publish',
      name: 'publish',
      component: () => import('@/pages/PublishPage.vue'),
    },
    {
      path: '/shop/:id',
      name: 'shop-detail',
      component: () => import('@/pages/ShopDetailPage.vue'),
    },
    {
      path: '/blog/:id',
      name: 'blog-detail',
      component: () => import('@/pages/BlogDetailPage.vue'),
    },
    {
      path: '/me',
      name: 'me',
      component: () => import('@/pages/ProfilePage.vue'),
    },
    {
      path: '/me/orders',
      name: 'my-orders',
      component: () => import('@/pages/MyOrdersPage.vue'),
    },
    {
      path: '/user/:id',
      name: 'user-profile',
      component: () => import('@/pages/ProfilePage.vue'),
    },
    {
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: () => import('@/pages/NotFoundPage.vue'),
    },
  ],
})
