// 从项目根目录运行。需要 Node.js、Playwright、Edge 及已启动的本机 MySQL 工作台。
const {chromium}=require('playwright')
const assert=require('node:assert/strict')
const base='http://127.0.0.1:5173/'
async function api(path,method='GET',data,code=200){
 const r=await (await fetch(base+'api/'+path,{method,headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})).json()
 assert.equal(r.code,code,r.message)
 return r.data
}
;(async()=>{
const browser=await chromium.launch({channel:'msedge',headless:true})
const page=await browser.newPage({viewport:{width:1440,height:960},deviceScaleFactor:1.5})
const errors=[]
page.on('pageerror',e=>{errors.push(e.message);console.log(e.message)})
page.setDefaultTimeout(15000)
const l=s=>page.locator(s)
const button=name=>page.getByRole('button',{name,exact:true})
const open=async()=>{await page.getByText('角色与术语库',{exact:false}).first().click();await l('.book').waitFor()}
const switchTo=async name=>{await l('.left-sidebar .el-select').click();await page.getByRole('option',{name}).click();await page.waitForTimeout(300)}
const fs=require('node:fs')
const png='frontend/src/assets/portraits.png', jpg='thesis/revision/mysql/fig_asset_manager.jpg'
const avatar=l('input[name=avatar]'), sprite=l('input[name=sprite]')
const name='图片验证'+Date.now()
const project=await api('projects','POST',{code:'IM_'+Date.now(),name,genre:'RPG'})
const list=()=>api('characters?projectId='+project.id)
const save=async()=>{await button('保存角色卡').click(); await l('.editor').waitFor({state:'hidden'})}
const show=async()=>{await page.goto(base,{waitUntil:'networkidle'});await switchTo(name);await open()}
const picUrl=(c,k)=>base+'api/characters/'+c.id+'/images/'+k+'?projectId='+project.id+'&v='+c[k+'Version']
const verify=async(c,k,file)=>{
 const r=await fetch(picUrl(c,k))
 assert.equal(r.status,200,k+' GET')
 assert.ok(r.headers.get('content-type').startsWith('image/'))
 assert.ok(Buffer.from(await r.arrayBuffer()).equals(fs.readFileSync(file)))
}
page.on('response',async r=>{if(r.url().includes('characters')&&r.headers()['content-type']?.includes('application/json')){
 try {const data=await r.json();if(data.code!==200) console.log('Error',data.message)} catch{}
}})
try {
 await show()
 await button('新增角色').click()
 const ed=l('.editor')
 await ed.getByPlaceholder('如 林夜').fill('临时画师')
 await ed.getByPlaceholder('如 CHAR_01').fill('PAINTER')
 await page.waitForTimeout(550)
 await avatar.setInputFiles(png)
 await page.getByText(/非空且不超过/).waitFor()
 await avatar.setInputFiles(jpg)
 await l('.preview.avatar img').waitFor()
 await sprite.setInputFiles(png)
 await l('.preview.sprite img').waitFor()
 await page.waitForTimeout(450)
 await save()
 await l('.gallery').waitFor()
 const a=(await list())[0]
 assert(!('avatarUpload' in a || 'spriteUpload' in a))
 assert(a.avatarVersion&&a.spriteVersion)
 await verify(a,'avatar',jpg)
 await verify(a,'sprite',png)
 console.log('PASS create both, content bytes, size limit')
 await page.reload({waitUntil:'networkidle'})
 await switchTo(name);await open()
 await l('.gallery').waitFor()
 await page.waitForFunction(()=>[...document.querySelectorAll('.gallery img,.custom-avatar')].every(i=>i.naturalWidth>0))
 await button('立绘 查看立绘').click()
 await l('.full-art').waitFor()
 await page.keyboard.press('Escape')
 await l('.full-art').waitFor({state:'hidden'})
 await button('编辑角色卡').click()
 await ed.getByPlaceholder(/身世/).fill('资料更新')
 await save()
 const b=(await list())[0]
 assert.equal(b.avatarVersion,a.avatarVersion)
 assert.equal(b.spriteVersion,a.spriteVersion)
 console.log('PASS reload, preview and text-only edits')
 const invalid='data:image/png;base64,YWJj'
 await api('characters/'+a.id,'PUT',{...b,description:'不能存入',avatarUpload:'',spriteUpload:invalid},400)
 assert.deepEqual((await list())[0],b)
 assert.equal((await fetch(picUrl(a,'avatar').replace('projectId='+project.id,'projectId=1'))).status,404)
 console.log('PASS rollback invalid file and wrong project')
 await button('编辑角色卡').click()
 await button('移除立绘').click()
 await button('取消').click()
 await l('.el-message-box .el-button--primary').click()
 await ed.waitFor({state:'hidden'})
 assert.deepEqual((await list())[0],b)
 await button('编辑角色卡').click()
 await button('移除头像').click()
 await sprite.setInputFiles(jpg)
 await page.waitForFunction(()=>document.querySelector('.preview.sprite img')?.src.startsWith('data:'))
 await save()
 const c=(await list())[0]
 assert(!c.avatarVersion)
 assert.notEqual(c.spriteVersion,b.spriteVersion)
 await verify(c,'sprite',jpg)
 assert.equal((await fetch(picUrl(a,'avatar'))).status,404)
 assert.equal((await fetch(picUrl(a,'sprite'))).status,404)
 await button('编辑角色卡').click()
 await button('移除立绘').click()
 await save()
 assert(!(await list())[0].spriteVersion)
 console.log('PASS discard, replace, remove and invalidate old URLs')
 assert.deepEqual(errors,[])
} finally {
 await browser.close()
 for(const c of await list())if(c.charCode==='PAINTER') await api('characters/'+c.id,'DELETE')
 await api('projects/'+project.id,'DELETE')
}
})().catch(e=>{console.error(e);process.exitCode=1})
