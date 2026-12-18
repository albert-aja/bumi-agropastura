import { createClient } from '@supabase/supabase-js'

// Used for sign-in only. All data goes through the backend API, which re-checks farm access.
export const supabase = createClient(
  import.meta.env.VITE_SUPABASE_URL ?? 'http://invalid.local',
  import.meta.env.VITE_SUPABASE_ANON_KEY ?? 'missing',
)
