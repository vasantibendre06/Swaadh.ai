import { preferenceLabel, type Preference } from '@swaadh/shared'

export function Personalise({ offered, chosen, onChosen, note, onNote }: {
  offered: Preference[]; chosen: Preference[]; onChosen: (chosen: Preference[]) => void; note: string; onNote: (note: string) => void
}) {
  return (
    <>
      {offered.length > 0 && (
        <fieldset className="choices">
          <legend>How would you like it?</legend>
          {offered.map((preference) => (
            <label key={preference}>
              <input
                type="checkbox" checked={chosen.includes(preference)}
                onChange={(e) => onChosen(e.target.checked ? [...chosen, preference] : chosen.filter((p) => p !== preference))}
              />
              {preferenceLabel[preference]}
            </label>
          ))}
        </fieldset>
      )}
      <label className="note">
        Note for the kitchen
        <textarea rows={2} maxLength={200} value={note} onChange={(e) => onNote(e.target.value)} />
      </label>
    </>
  )
}
