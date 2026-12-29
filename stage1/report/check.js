const {chromium}=require('playwright');(async()=>{const b=await chromium.launch();
for(const [n,w,d] of [['m',400,0],['p',1100,1]]){const p=await b.newPage({viewport:{width:w,height:900},colorScheme:d?'dark':'light'});p.on('pageerror',e=>console.log('ERR',e.message));p.on('console',m=>m.type()=='error'&&console.log('C',m.text().slice(0,200)));
await p.goto('file://'+process.argv[2]);await p.waitForSelector('#cands button',{timeout:60000});
console.log(n,await p.$$eval('#cands button',x=>x.slice(0,5).map(y=>y.textContent)),await p.evaluate(()=>[document.documentElement.scrollWidth,innerWidth]));
await p.click('#cands button');console.log(await p.textContent('#doc'));
await p.click('#wipe');await p.fill('#kana','');await p.locator('#kana').pressSequentially('kyounokaigiwotyouseisuru');console.log(await p.inputValue('#kana'),await p.textContent('#doc'));await p.keyboard.press(' ');console.log('変換',await p.textContent('#doc'));await p.keyboard.press('Enter');console.log('確定',await p.textContent('#doc'));
const k=await p.locator('#pad button').nth(1).boundingBox();const f=async(dx,dy)=>{await p.mouse.move(k.x+30,k.y+30);await p.mouse.down();await p.mouse.move(k.x+30+dx,k.y+30+dy);await p.mouse.up()};
await p.locator('#pad').scrollIntoViewIfNeeded();Object.assign(k,await p.locator('#pad button').nth(1).boundingBox());await f(0,0);await f(0,-40);console.log('flick',await p.inputValue('#kana'));
await p.locator('#pad button').nth(3).click();console.log('back',await p.inputValue('#kana'),await p.textContent('#ms'));
await p.evaluate(()=>scrollTo(0,0));await p.screenshot({path:process.argv[3]+n+'.png',fullPage:true});}
await b.close()})()
