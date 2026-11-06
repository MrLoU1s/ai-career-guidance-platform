import { Suspense, lazy } from 'react'

import { Loading, SkeletonText } from './components/states.jsx'

/**
 * A screen fetched when it is first opened (Sprint 8C.5; design-system.md §25): the screens a student reaches seldom, the administrator's
 * screens and the account links from an email stay out of the first download, so a phone reads the assistant, Careers, CV coaching and
 * Profile and nothing else. While the file comes, the screen's place holds the same quiet skeleton every other loading place does. A file
 * that cannot be fetched (the connection dropped) throws, and the error boundary round the screen says so with "Try again".
 *
 * @param load the dynamic import, `() => import('./pages/Interview.jsx')`
 * @param name the screen's exported name, `'Interview'`
 */
export function lazyScreen(load, name) {
  const Screen = lazy(() => load().then((module) => ({ default: module[name] })))
  function LazyScreen(props) {
    return (
      <Suspense
        fallback={
          <Loading what="Loading this screen…">
            <SkeletonText lines={3} />
          </Loading>
        }
      >
        <Screen {...props} />
      </Suspense>
    )
  }
  LazyScreen.displayName = `Lazy(${name})`
  return LazyScreen
}
