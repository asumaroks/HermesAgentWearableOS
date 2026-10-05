document.getElementById('generate').addEventListener('click', () => {
  try {
    const url = new URL(document.getElementById('endpoint').value.trim());
    if (!['https:','http:'].includes(url.protocol) || url.username || url.password || url.search || url.hash) throw new Error('Введите HTTP(S)-адрес без учётных данных и параметров');
    if (['localhost','127.0.0.1','[::1]'].includes(url.hostname)) throw new Error('Укажите доступный часам LAN/VPN адрес');
    const payload = JSON.stringify({endpoint:url.href.replace(/\/$/,''),name:document.getElementById('name').value.trim(),id:crypto.randomUUID()});
    document.getElementById('payload').value = payload;
    document.getElementById('error').textContent = url.protocol === 'http:' ? 'HTTP не шифрует соединение. Используйте только в доверенной сети.' : '';
    const qr = qrcode(0,'M');
    qr.addData(payload);
    qr.make();
    const canvas = document.getElementById('qr');
    const count = qr.getModuleCount();
    const size = 5;
    canvas.width = canvas.height = (count+8)*size;
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#fff'; ctx.fillRect(0,0,canvas.width,canvas.height);
    ctx.fillStyle = '#000';
    for(let r=0;r<count;r++) for(let c=0;c<count;c++) if(qr.isDark(r,c)) ctx.fillRect((c+4)*size,(r+4)*size,size,size);
  } catch(error) { document.getElementById('error').textContent = error.message; }
});
