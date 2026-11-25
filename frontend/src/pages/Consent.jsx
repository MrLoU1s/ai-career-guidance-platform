import { useEffect } from 'react'

import { useAuth } from '../auth/AuthContext.jsx'
import { useCanonical } from '../canonical.js'
import { ConsentStatement } from '../components/ConsentStatement.jsx'
import { PublicPage, TextLink } from '../components/ui.jsx'
import { SITE_NAME } from '../routes.js'

/**
 * The consent statement on a page of its own (Decision 140): open to anyone, signed in or not, so that "the consent statement" beside the
 * box on "Create your account" opens it, and so that Google's consent screen can link to it as the privacy policy and the terms. It is
 * the statement the student agrees to, laid out as the review page draws it (design-system.md §28); the same component is Settings'
 * Consent statement.
 */
export function Consent() {
  const { session } = useAuth()
  useEffect(() => {
    document.title = `Consent statement · ${SITE_NAME}`
  }, [])
  // index.html names the home page as the canonical address; this page is its own (Decision 159), and is the page Google holds as the privacy policy
  useCanonical('/consent')
  return (
    <PublicPage>
      <div className="flex flex-col gap-2">
        <h1 className="text-title-1">Consent statement</h1>
        <p className="text-text-secondary">What you agree to when you create an account, and what happens to what you give the platform.</p>
      </div>
      <ConsentStatement id="consent-statement" titleId="consent-title" title="The full statement" />
      <div className="flex flex-wrap gap-x-6">
        {session === null ? (
          <>
            <TextLink to="/create-account">Create an account</TextLink>
            <TextLink to="/sign-in">Sign in</TextLink>
          </>
        ) : (
          <TextLink to="/">Back to the platform</TextLink>
        )}
      </div>
    </PublicPage>
  )
}
