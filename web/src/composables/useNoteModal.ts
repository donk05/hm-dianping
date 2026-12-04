import { ref } from 'vue'

const activeBlogId = ref<string | null>(null)
let pushedHistoryState = false

function runWithViewTransition(fn: () => void) {
  const doc = document as Document & {
    startViewTransition?: (cb: () => void) => void
  }
  const prefersReduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  if (doc.startViewTransition && !prefersReduced) {
    doc.startViewTransition(fn)
  } else {
    fn()
  }
}

if (typeof window !== 'undefined') {
  window.addEventListener('popstate', (event) => {
    const modalId = event.state?.cornerModalBlogId as string | undefined
    if (modalId) {
      activeBlogId.value = modalId
      pushedHistoryState = true
    } else if (activeBlogId.value) {
      activeBlogId.value = null
      pushedHistoryState = false
    }
  })
}

export function useNoteModal() {
  function openNote(blogId: string) {
    if (!blogId) return
    runWithViewTransition(() => {
      activeBlogId.value = blogId
    })
    if (window.location.pathname !== `/blog/${blogId}`) {
      window.history.pushState({ cornerModalBlogId: blogId }, '', `/blog/${blogId}`)
      pushedHistoryState = true
    }
  }

  function closeNote(silentNavigateAway = false) {
    if (!activeBlogId.value) return
    const shouldGoBack = pushedHistoryState && !silentNavigateAway
    runWithViewTransition(() => {
      activeBlogId.value = null
    })
    pushedHistoryState = false
    if (shouldGoBack) {
      window.history.back()
    }
  }

  return {
    activeBlogId,
    openNote,
    closeNote,
  }
}
