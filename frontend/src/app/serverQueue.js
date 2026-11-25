export function createServerQueue() {
  let chain = Promise.resolve()
  return task => {
    const run = chain.then(task)
    chain = run.then(() => {}, () => {})
    return run
  }
}
