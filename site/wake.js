// The free server sleeps when nobody uses it. Wake it now, so the next page opens quickly.
const status = document.getElementById('status')
const slow = setTimeout(() => { status.textContent = 'Starting the server… the first visit after a quiet spell can take up to a minute.' }, 1500)
async function wake(tries) {
  try {
    const reply = await fetch('/api/health', { cache: 'no-store' })
    if (!reply.ok) throw new Error(String(reply.status))
    clearTimeout(slow)
    status.textContent = status.textContent ? 'Ready.' : ''
    status.className = 'status ok'
  } catch {
    if (tries > 0) setTimeout(() => wake(tries - 1), 4000)
    else { clearTimeout(slow); status.textContent = 'The server isn’t answering right now. Please try again in a minute.' }
  }
}
wake(20)
