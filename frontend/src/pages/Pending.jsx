// Stage 1 placeholders for the two built modules whose screens arrive later in this sprint: the Profile screen
// in Stage 3 and Guidance in Stage 4. They exist so the navigation has somewhere to go while the shell is built,
// hold no controls, and are replaced before anything is deployed.

export function GuidancePending() {
  return <h1 className="text-3xl">Guidance</h1>
}

export function ProfilePending() {
  return <h1 className="text-3xl">Your profile</h1>
}
