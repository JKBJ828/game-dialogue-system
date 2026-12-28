// 仅创建并清理本次测试项目与临时样本。需要运行本地工作台和 Edge。
const {chromium} = require('playwright')
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const base = 'http://127.0.0.1:5173/'
async function api(endpoint, method='GET', data) {
  const res = await fetch(base+'api/'+endpoint, {method,headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})
  const r = await res.json()
  assert.equal(r.code,200,r.message)
  return r.data
}

;(async()=>{
  const code = 'EXT_TEST_'+Date.now()
  const dir = await fs.mkdtemp(path.join(__dirname,'../tmp/ext-'))
  const file = path.join(dir,'lines.csv')
  const csv = 'id,title,speaker,text,points\r\na,章节A,旁白,hello,10\r\na,章节A,旁白,end,20\r\nb,章节B,旁白,world,30\r\n'
  await fs.writeFile(file,csv)
  let p,browser
  try {
    p = await api('projects','POST',{name:code,code,genre:'AVG'})
    const endpoint = 'external/projects/'+p.id
    browser = await chromium.launch({channel:'msedge',headless:true})
    const page = await browser.newPage({viewport:{width:1650,height:960}})
    page.setDefaultTimeout(7000)
    const errors=[]
    page.on('pageerror',e=>errors.push(e.message))
    const btn = name => page.getByRole('button',{name,exact:true})
    const tag = page.locator('.chapter-item .el-tag')
    const area = page.locator('.inspector-panel textarea').first()
    await page.goto(base,{waitUntil:'networkidle'})
    await page.locator('.left-sidebar .el-select').click()
    await page.getByRole('option',{name:code}).click()
    await btn('导入表').click()
    await page.getByPlaceholder(/如 E:/).fill(file)
    await btn('导入并生成分类').click()
    await tag.first().waitFor()
    assert.deepEqual(await tag.allTextContents(),['已导入','已导入'])
    const {bindings} = await api(endpoint)
    assert.equal(bindings.length,2)
    assert.equal(await fs.readFile(file,'utf8'),csv)
    const edit = async value => {
      await area.fill(value)
      await Promise.all([page.waitForResponse(r=>r.url().includes('/nodes/') && r.request().method()==='PUT'),btn('保存节点修改').click()])
    }
    const status = async (i,text) => page.waitForFunction(([i,text])=>
      document.querySelectorAll('.chapter-item .el-tag')[i]?.innerText.trim()===text,[i,text])
    await edit('first-change')
    await page.locator('.chapter-item').nth(1).click()
    await page.waitForFunction(()=>document.querySelector('.inspector-panel textarea')?.value==='world')
    await edit('second-change')
    await status(0,'已写回')
    await status(1,'已写回')
    const after = await fs.readFile(file,'utf8')
    assert.ok(after.includes('first-change,10') && after.includes('end,20') && after.includes('second-change,30'))
    assert.equal(await fs.readFile(file+'.bak','utf8'),csv)
    console.log('PASS UI import, per-chapter sync, CSV row values and backup')
    await page.route('**/writeback?onlyAuto=true',route=>route.abort(),{times:1})
    await edit('retry-change')
    await status(1,'失败')
    assert.equal(await fs.readFile(file,'utf8'),after)
    await btn('立即写回').click()
    await status(1,'已写回')
    const final = await fs.readFile(file,'utf8')
    assert.ok(final.includes('retry-change'))
    assert.equal((await api(endpoint+'/import','POST',{path:file})).importedFileCount,0)
    console.log('PASS failed auto request, manual retry and duplicate import guard')
    await api('chapters/'+bindings[0].chapterId,'DELETE')
    assert.equal((await api(endpoint)).bindings.length,1)
    assert.ok((await api('projects')).some(q=>q.id===p.id && q.code===code))
    await api('projects/'+p.id+'?cascade=true','DELETE')
    assert.deepEqual(await api(endpoint),{sources:[],bindings:[]})
    assert.equal(await fs.readFile(file,'utf8'),final)
    assert.deepEqual(errors,[])
    console.log('PASS chapter and project cleanup, disk file unchanged by deletion')
  } finally {
    if(browser)await browser.close()
    if(p && (await api('projects')).some(q=>q.id===p.id && q.code===code))await api('projects/'+p.id+'?cascade=true','DELETE')
    for (const f of [file,file+'.bak',file+'.lunwen.tmp']) await fs.rm(f,{force:true})
    await fs.rmdir(dir)
  }
})().catch(e=>{ console.error(e);process.exitCode=1 })
