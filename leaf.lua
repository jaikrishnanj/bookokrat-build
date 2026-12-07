-- Place next to leaf.py in stdpath('config')/plugin.
if vim.g.loaded_leaf then return end
vim.g.loaded_leaf = true
if vim.g.leaf_anchor == nil then vim.g.leaf_anchor = 1 end
-- Leaf opens the project itself; avoid VimTeX launching Android's generic viewer.
if vim.g.leaf_auto ~= 0 then vim.g.vimtex_view_automatic = 0 end
local dir = vim.fn.fnamemodify(debug.getinfo(1, 'S').source:sub(2), ':p:h')
local job, session, pending, lastwin
local watcher, master, projectRoot
local automatic, stopped, opened, activePdf
local function note(s) vim.notify('Leaf: '..s) end
local function send(t) vim.fn.chansend(job, vim.json.encode(t)..'\n') end
local function open()
  if not session then return note('Run :LeafStart first') end
  opened=true
  local code = session.port..'-'..session.token
  if vim.g.leaf_manual == 1 or vim.fn.executable('am') == 0 then
    return note('Pair in Leaf: '..code)
  end
  local package=(vim.env.PREFIX or ''):match('^/data/data/([^/]+)/files/usr/?$')
    or (vim.env.PREFIX or ''):match('^/data/user/%d+/([^/]+)/files/usr/?$') or 'com.termux'
  vim.system({'am','start','-n','io.leaftex.viewer/.Main','--es','termux_package',package,
    '--ez','switch_focus',vim.g.leaf_focus == 0 and 'false' or 'true','--es','pair',code},
    {text=true},vim.schedule_wrap(function(r)
      if r.code ~= 0 or (r.stderr or ''):find('Error') then
        note('Open Leaf manually and use :LeafPair')
      end
    end))
end
local ns=vim.api.nvim_create_namespace('LeafAnchor')
local tracked,known={},{}
local function resetmarks()
  for b in pairs(tracked) do
    if vim.api.nvim_buf_is_valid(b) then vim.api.nvim_buf_clear_namespace(b,ns,0,-1) end
  end
  tracked,known={},{}
end
local function attach(b)
  if not vim.api.nvim_buf_is_loaded(b) or vim.bo[b].modified then return end
  local path=vim.uv.fs_realpath(vim.api.nvim_buf_get_name(b))
  if not path then return end
  tracked[b]=tracked[b] or {}
  for _,m in ipairs(known) do
    if path==m.path and not tracked[b][m.id] then
      local line=vim.api.nvim_buf_get_lines(b,m.row,m.row+1,false)[1]
      if line then
        local x=vim.fn.byteidxcomp(line,m.start)
        if x>=0 and line:sub(x+1,x+#m.text)==m.text then
          local id=vim.api.nvim_buf_set_extmark(b,ns,m.row,x,{end_row=m.row,end_col=x+#m.text,
            right_gravity=true,end_right_gravity=false,undo_restore=true,invalidate=true})
          tracked[b][m.id]={id=id,file=m.file}
        end
      end
    end
  end
end
vim.api.nvim_create_autocmd('BufReadPost',{callback=function(e) if #known>0 then attach(e.buf) end end})
vim.api.nvim_create_autocmd('BufUnload',{callback=function(e) tracked[e.buf]=nil end})
vim.api.nvim_create_autocmd('BufWritePost',{callback=function(e)
  if not job or not next(tracked[e.buf] or {}) then return end
  local lines=vim.api.nvim_buf_get_lines(e.buf,0,-1,false)
  local hash=vim.fn.sha256(table.concat(lines,'\n'))
  local marks={}
  for key,m in pairs(tracked[e.buf]) do
    local pos=vim.api.nvim_buf_get_extmark_by_id(e.buf,ns,m.id,{details=true})
    local row,x,d=unpack(pos)
    local rec={file=m.file,hash=hash,lost=true}
    if d and not d.invalid and row==d.end_row and d.end_col>x then
      rec.row=row;rec.start=vim.fn.strchars(lines[row+1]:sub(1,x))
      rec['end']=vim.fn.strchars(lines[row+1]:sub(1,d.end_col));rec.lost=false
    end
    marks[key]=rec
  end
  send({cmd='moves',marks=marks})
end})
local function receive(e)
  if e.event == 'ready' then
    session=e
    if pending then send(pending); pending=nil; if vim.g.leaf_focus == 0 then open() end elseif not automatic or vim.g.leaf_auto_open ~= 0 then open() end
  elseif e.event == 'anchors' then
    known=e.marks
    local keep={}
    for _,m in ipairs(known) do keep[m.id]=true end
    for b,entries in pairs(tracked) do
      for key,m in pairs(entries) do
        if not keep[key] or not vim.bo[b].modified then
          vim.api.nvim_buf_del_extmark(b,ns,m.id);entries[key]=nil
        end
      end
    end
    for _,b in ipairs(vim.api.nvim_list_bufs()) do attach(b) end
  elseif e.event == 'view' then
    if vim.g.leaf_focus ~= 0 or not opened then open() end
  elseif e.event == 'corrections' then
    if #e.items==0 then return note('No open corrections') end
    vim.ui.select(e.items,{prompt='Leaf corrections',format_item=function(v) return v.title end},
      function(v) if v and job then send({cmd='select',id=v.id}) end end)
  elseif e.event == 'error' or e.event == 'info' then note(e.message)
  elseif e.event == 'edit' then
    local buf=vim.fn.bufadd(e.path)
    vim.fn.bufload(buf)
    local win=vim.fn.bufwinid(buf)
    if win == -1 then win=lastwin end
    if not win or not vim.api.nvim_win_is_valid(win) then win=vim.api.nvim_get_current_win() end
    vim.api.nvim_set_current_win(win)
    if vim.api.nvim_win_get_buf(win) ~= buf then
      if vim.bo.modified and not vim.o.hidden then vim.cmd('split') end
      vim.api.nvim_win_set_buf(0,buf)
    end
    lastwin=vim.api.nvim_get_current_win()
    vim.api.nvim_win_set_cursor(0,{math.min(e.line,vim.api.nvim_buf_line_count(buf)),0})
    vim.cmd('normal! zvzz')
    vim.cmd('redraw')
  end
end
local function stop()
  resetmarks()
  if job then vim.fn.jobstop(job) end
  if watcher then vim.fn.jobstop(watcher); watcher=nil end
  job,session,pending=nil,nil,nil
end
local function view()
  lastwin=vim.api.nvim_get_current_win()
  local q={cmd='view',path=vim.api.nvim_buf_get_name(0),line=vim.fn.line('.')}
  if session then send(q) else pending=q end
end
local function bind(buf)
  if vim.g.leaf_map ~= 0 and vim.api.nvim_buf_is_valid(buf) and vim.bo[buf].filetype:match('tex$') then
    vim.keymap.set('n','<localleader>lv','<Cmd>LeafView<CR>',{buffer=buf,desc='Leaf forward search'})
  end
end
local function resolve(arg)
  local v={}
  if vim.fn.exists('b:vimtex.tex')==1 then v.tex=vim.fn.eval('b:vimtex.tex') end
  local source=v.tex or vim.api.nvim_buf_get_name(0)
  local root=vim.fn.fnamemodify(v.tex or vim.api.nvim_buf_get_name(0),':p:h')
  local pdf
  if arg ~= '' then
    pdf=vim.fn.fnamemodify(vim.fn.expand(arg),':p')
    if not v.tex then root=vim.fn.fnamemodify(vim.api.nvim_buf_get_name(0),':p:h') end
  else
    if v.tex then
      local ok,file=pcall(vim.fn.eval,"b:vimtex.compiler.get_file('pdf')")
      if not ok or file=='' then
        ok,file=pcall(vim.fn.eval,"b:vimtex.compiler.get_output_signature('pdf')")
      end
      if ok and type(file)=='string' and file~='' then
        pdf=file:sub(1,1)=='/' and file or root..'/'..file
      end
    end
    pdf=pdf or vim.fn.fnamemodify(v.tex or vim.api.nvim_buf_get_name(0),':p:r')..'.pdf'
  end
  if vim.g.leaf_root then root=vim.fn.fnamemodify(vim.g.leaf_root,':p') end
  return source,root,pdf
end
local function start(arg,forward,auto,reuse)
  local source,root,pdf=resolve(arg)
  if reuse and job and master then source,root,pdf=master,projectRoot,activePdf end
  local keepWatcher=reuse and watcher
  if keepWatcher then watcher=nil end
  stop()
  if keepWatcher then watcher=keepWatcher end
  projectRoot=root
  stopped=false;automatic=auto;opened=false;master=source;activePdf=pdf
  lastwin=vim.api.nvim_get_current_win()
  if vim.fn.executable('python')==0 then return note('Run pkg install python') end
  local tail=''
  local args={'python',dir..'/leaf.py',root,pdf,master}
  if vim.g.leaf_anchor==1 then table.insert(args,'--anchor') end
  job=vim.fn.jobstart(args,{
    on_stdout=function(id,data)
      if job~=id then return end
      data[1]=tail..data[1]
      tail=table.remove(data)
      for _,line in ipairs(data) do
        local ok,e=pcall(vim.json.decode,line)
        if ok then local done,err=pcall(receive,e); if not done then note(tostring(err)) end end
      end
    end,
    on_stderr=function(_,d) if d[1]~='' then note(table.concat(d,' ')) end end,
    on_exit=function(id) if job==id then job,session=nil,nil end end
  })
  if job<=0 then job=nil; return note('Cannot start Python') end
  for _,b in ipairs(vim.api.nvim_list_bufs()) do bind(b) end
  if forward then view() end
end
local function autostart(buf)
  vim.schedule(function()
    if not vim.api.nvim_buf_is_valid(buf) or buf~=vim.api.nvim_get_current_buf() then return end
    if vim.bo[buf].buftype~='' or not vim.bo[buf].filetype:match('tex$')
        or vim.api.nvim_buf_get_name(buf)=='' then return end
    bind(buf)
    if not job and not stopped and vim.g.leaf_auto ~= 0 and vim.fn.executable('synctex')==1 then
      start('',false,true)
    elseif job and automatic and not watcher and vim.fn.exists('b:vimtex.tex')==1 then
      local source,_,pdf=resolve('')
      if source~=master or pdf~=activePdf then start('',false,true) end
    end
  end)
end
vim.api.nvim_create_autocmd({'FileType','BufEnter','VimEnter'},{callback=function(e) autostart(e.buf) end})
vim.api.nvim_create_autocmd('User',{pattern='VimtexEventInitPost',callback=function()
  autostart(vim.api.nvim_get_current_buf())
end})
-- Also handle a plugin loaded after the initial FileType/BufEnter events.
autostart(vim.api.nvim_get_current_buf())
vim.api.nvim_create_user_command('LeafStart',function(a) start(a.args,false) end,{nargs='?',complete='file'})
vim.api.nvim_create_user_command('LeafView',function() if job then view() else start('',true) end end,{})
vim.api.nvim_create_user_command('LeafWatch',function()
  if watcher then return note('Already watching') end
  if vim.fn.executable('latexmk')==0 then return note('Install latexmk or use your existing compiler') end
  if not job then start('',false) end
  if not job then return end
  watcher=vim.fn.jobstart({'latexmk','-pvc','-view=none','-pdf','-synctex=1',
    '-interaction=nonstopmode','-file-line-error',vim.fn.fnamemodify(master,':t')},{
    cwd=vim.fn.fnamemodify(master,':h'),
    on_exit=function(id,code) if id==watcher then
      watcher=nil;note('latexmk stopped ('..code..'). Check the TeX log.')
    end end})
end,{})
vim.api.nvim_create_user_command('LeafOpen',open,{})
vim.api.nvim_create_user_command('LeafPair',function()
  if session then note(session.port..'-'..session.token) else note('Run :LeafStart first') end
end,{})
vim.api.nvim_create_user_command('LeafStop',function() stopped=true;stop() end,{})
vim.api.nvim_create_autocmd('VimLeavePre',{callback=stop})

for name,action in pairs({Next='next',Prev='prev',Resolve='resolve',Corrections='list'}) do
  vim.api.nvim_create_user_command('Leaf'..name,function()
    if session then send({cmd=action}) else note('Open a TeX file first') end
  end,{})
end

vim.api.nvim_create_user_command('LeafAnchor',function(a)
  if a.args~='on' and a.args~='off' then return note('Use :LeafAnchor on or :LeafAnchor off') end
  vim.g.leaf_anchor=a.args=='on' and 1 or 0
  start('',false,false,true)
  note('Anchors '..a.args)
end,{nargs=1})
vim.api.nvim_create_user_command('LeafPin',function(a)
  if not job or vim.g.leaf_anchor~=1 then return note('Run :LeafAnchor on first') end
  if vim.bo.modified or a.line1~=a.line2 or a.range==0 then return note('Select saved text on one line') end
  local left,right=vim.fn.getpos("'<"),vim.fn.getpos("'>")
  if left[2]~=a.line1 or right[2]~=a.line1 then return note('Use a one-line visual selection') end
  local line=vim.fn.getline(a.line1)
  local last=math.min(#line,right[3])
  while last<#line and line:byte(last+1)>=128 and line:byte(last+1)<192 do last=last+1 end
  send({cmd='pin',path=vim.api.nvim_buf_get_name(0),row=a.line1-1,start=left[3]-1,endcol=last})
end,{range=true})
