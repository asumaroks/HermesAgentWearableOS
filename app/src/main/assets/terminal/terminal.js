const terminal = new Terminal({fontSize:11,fontFamily:'monospace',cursorBlink:true,scrollback:2000,theme:{background:'#000000',foreground:'#d4f27a'}});
terminal.open(document.getElementById('terminal'));
terminal.onData(value => HermesTerminal.input(value));
function resize() {
  const cols = Math.max(10, Math.floor(window.innerWidth / 6.7));
  const rows = Math.max(4, Math.floor(window.innerHeight / 13));
  terminal.resize(cols,rows);
  HermesTerminal.resize(cols,rows);
}
window.writeTerminal = value => terminal.write(value);
window.addEventListener('resize',resize);
resize();
terminal.focus();
