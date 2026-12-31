// @vitest-environment jsdom
import { act } from 'react'
import { createRoot } from 'react-dom/client'
import { describe, expect, it, vi } from 'vitest'
import type { AnimalGroup, Farm } from '../../types/api'
import FlockPlacementForm from './FlockPlacementForm'

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true

describe('FlockPlacementForm', () => {
  it('saves the stored placement age again instead of a blank one', async () => {
    const save = vi.fn()
    const host = document.body.appendChild(document.createElement('div'))
    const root = createRoot(host)
    await act(async () => root.render(
      <FlockPlacementForm
        farm={{ id: 'f1', timezone: 'Asia/Jakarta' } as Farm}
        herd={{ id: 'g1', placedOn: '2026-12-01', placedAgeDays: 7 } as AnimalGroup}
        locale="en" busy={false} onSave={save}
      />,
    ))

    await act(async () => host.querySelector('form')!.requestSubmit())

    expect(save).toHaveBeenCalledWith({ placedOn: '2026-12-01', placedAgeDays: 7 })
    await act(async () => root.unmount())
    host.remove()
  })
})
