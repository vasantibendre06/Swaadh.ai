export function Stepper({ value, min, max = 20, onChange, disabled, label }: {
  value: number; min: number; max?: number; onChange: (value: number) => void; disabled?: boolean; label: string
}) {
  return (
    <div className="stepper" role="group" aria-label={`Quantity of ${label}`}>
      <button type="button" aria-label={value === 1 && min === 0 ? `Remove ${label}` : 'One less'} disabled={disabled || value <= min} onClick={() => onChange(value - 1)}>−</button>
      <output>{value}</output>
      <button type="button" aria-label="One more" disabled={disabled || value >= max} onClick={() => onChange(value + 1)}>+</button>
    </div>
  )
}
