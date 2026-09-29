// The two route preferences a student ticks, and the notice under them (FR-02; Decision 46(b) and (e)).
// These are the words of datasets/curation-rules.json's recommender.route_preferences, which match Figure 4.15
// word for word. The rule file is not part of the frontend image, so they are typed here once, and a test reads
// the rule file and fails if any of them drifts. The ids are what the API stores (V5 migration).

export const ROUTE_PREFERENCES = [
  { id: 'avoid-internship', label: 'Avoid a compulsory internship or pupillage after my degree' },
  { id: 'avoid-exam', label: 'Avoid extra professional or licensure exams after my degree' },
]

export const PROFILE_NOTICE =
  "Checked against what each career's recorded entry route states. Location, working hours and pay can't be checked — confirm those with institutions and employers."
