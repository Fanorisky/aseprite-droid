-- Runs in the complete Android GUI with Lua scripting enabled.
local base = app.fs.filePath(app.scriptPath)
local report = base .. '/editor-smoke-result.txt'
local function run()
  assert(app.isUIAvailable, 'GUI unavailable')
  assert(app.os.name == 'Android', 'Wrong platform')
  local sprite = Sprite(32, 24, ColorMode.RGB)
  sprite.layers[1].name = 'Pixels'
  app.fgColor = Color{r=240, g=40, b=70, a=255}
  app.useTool{tool='pencil', points={Point(2, 3), Point(12, 3)}}
  local red = app.pixelColor.rgba(240, 40, 70, 255)
  assert(sprite.cels[1].image:getPixel(0, 0) == red)
  local before = sprite.cels[1].image.bytes
  app.command.NewLayer{name='Second'}
  assert(#sprite.layers == 2)
  app.undo()
  assert(#sprite.layers == 1)
  app.redo()
  assert(#sprite.layers == 2)
  sprite:newFrame()
  sprite.frames[1].duration = 0.12
  sprite.frames[2].duration = 0.2
  sprite.selection:select(Rectangle(1, 1, 8, 8))
  assert(not sprite.selection.isEmpty)
  sprite.selection:deselect()
  local native = base .. '/android-roundtrip.aseprite'
  sprite:saveAs(native)
  local reopened = Sprite{fromFile=native}
  assert(reopened.width == 32 and reopened.height == 24)
  assert(#reopened.layers == 2 and #reopened.frames == 2)
  assert(reopened.layers[1].name == 'Pixels')
  assert(reopened.layers[1]:cel(1).image.bytes == before)
  assert(math.abs(reopened.frames[2].duration - 0.2) < 0.001)
  reopened:saveAs(base .. '/android-export.gif')
  app.command.ExportSpriteSheet{
    ui=false, type=SpriteSheetType.HORIZONTAL,
    textureFilename=base .. '/android-sheet.png',
    dataFilename=base .. '/android-sheet.json'}
  assert(app.fs.isFile(base .. '/android-sheet.png'))
  assert(app.fs.isFile(base .. '/android-sheet.json'))
  app.activeSprite = reopened
  app.command.FitScreen()
  app.refresh()
end
local ok, err = xpcall(run, debug.traceback)
local output = assert(io.open(report, 'w'))
output:write(ok and 'PASS\n' or ('FAIL\n' .. tostring(err) .. '\n'))
output:close()
if not ok then error(err) end
