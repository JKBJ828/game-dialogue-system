// 每章独立防抖。同一文件的读改写必须串行，避免后完成的请求覆盖前一个章节。
export function createWritebackQueue(write, delay = 600) {
  const timers = new Map()
  const tails = new Map()

  function cancel(chapterId) {
    clearTimeout(timers.get(chapterId))
    timers.delete(chapterId)
  }

  function run(binding, automatic = false) {
    const { chapterId, sourceId } = binding
    cancel(chapterId)
    const previous = tails.get(sourceId) || Promise.resolve()
    const task = previous.then(() => write(binding, automatic))
    const finish = () => {
      if (tails.get(sourceId) === tail) tails.delete(sourceId)
    }
    const tail = task.then(finish, finish)
    tails.set(sourceId, tail)
    return task
  }

  function schedule(binding) {
    const id = binding.chapterId
    cancel(id)
    timers.set(id, setTimeout(() => run(binding, true), delay))
  }

  return { schedule, run, cancel, busy: () => timers.size > 0 || tails.size > 0 }
}
