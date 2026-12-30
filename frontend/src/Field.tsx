import { useId, type InputHTMLAttributes } from 'react'

type Props = InputHTMLAttributes<HTMLInputElement> & { label: string; error?: string; hint?: string }

export function Field({ label, error, hint, ...input }: Props) {
  const id = useId()
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <input id={id} aria-invalid={error ? true : undefined} aria-describedby={error || hint ? id + '-help' : undefined} {...input} />
      {(error || hint) && <small id={id + '-help'} className={error ? 'error' : undefined}>{error ?? hint}</small>}
    </div>
  )
}
