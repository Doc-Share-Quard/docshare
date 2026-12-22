import { useLayoutEffect, useRef } from 'react'

export function useDialog() {
  const ref = useRef<HTMLDialogElement>(null)
  useLayoutEffect(() => {
    const dialog = ref.current!
    const trigger = document.activeElement
    dialog.showModal()
    dialog.querySelector<HTMLElement>('[data-initial-focus]')?.focus()
    return () => {
      dialog.close()
      if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus()
    }
  }, [])
  return ref
}

// WebKit не всегда фокусирует кнопку при клике. Запоминаем её до showModal().
export function dialogTrigger(open: () => void) {
  return ({ currentTarget }: { currentTarget: HTMLButtonElement }) => {
    currentTarget.focus({ preventScroll: true })
    open()
  }
}
