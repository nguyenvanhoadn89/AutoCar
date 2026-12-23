Add-Type -AssemblyName System.Drawing
# Vẽ biểu tượng trên khung 1024: xe nhìn từ trước chạy trên đường, chân trời hoàng hôn
function C($hex,$a=255){ $n=[Convert]::ToInt32($hex,16); [Drawing.Color]::FromArgb($a,($n -shr 16) -band 255,($n -shr 8) -band 255,$n -band 255) }
function Grad($x1,$y1,$x2,$y2,$stops){ $b=New-Object Drawing.Drawing2D.LinearGradientBrush ((New-Object Drawing.PointF $x1,$y1),(New-Object Drawing.PointF $x2,$y2),(C '000000'),(C 'ffffff')); $cb=New-Object Drawing.Drawing2D.ColorBlend $stops.Count; $cb.Colors=[Drawing.Color[]]($stops|%{$_[1]}); $cb.Positions=[single[]]($stops|%{$_[0]}); $b.InterpolationColors=$cb; $b.WrapMode='TileFlipXY'; $b }
function Round($x,$y,$w,$h,$r){ $p=New-Object Drawing.Drawing2D.GraphicsPath; $d=2*$r; $p.AddArc($x,$y,$d,$d,180,90); $p.AddArc($x+$w-$d,$y,$d,$d,270,90); $p.AddArc($x+$w-$d,$y+$h-$d,$d,$d,0,90); $p.AddArc($x,$y+$h-$d,$d,$d,90,90); $p.CloseFigure(); $p }
function Poly($pts){ $p=New-Object Drawing.Drawing2D.GraphicsPath; $a=@(); for($i=0;$i -lt $pts.Count;$i+=2){$a+=New-Object Drawing.PointF $pts[$i],$pts[$i+1]}; $p.AddPolygon([Drawing.PointF[]]$a); $p }
function Mirror($pts){ $o=@($pts); for($i=$pts.Count-2;$i -ge 0;$i-=2){ $o+=(1024-$pts[$i]); $o+=$pts[$i+1] }; $o }
function Curve($pts,$t=0.35){ $p=New-Object Drawing.Drawing2D.GraphicsPath; $a=@(); for($i=0;$i -lt $pts.Count;$i+=2){$a+=New-Object Drawing.PointF $pts[$i],$pts[$i+1]}; $p.AddClosedCurve([Drawing.PointF[]]$a,$t); $p }
function Glow($g,$cx,$cy,$rx,$ry,$c,$a){ $p=New-Object Drawing.Drawing2D.GraphicsPath; $p.AddEllipse($cx-$rx,$cy-$ry,2*$rx,2*$ry); $b=New-Object Drawing.Drawing2D.PathGradientBrush $p; $b.CenterColor=(C $c $a); $b.SurroundColors=[Drawing.Color[]]@((C $c 0)); $g.FillPath($b,$p) }
function Draw-Icon($g,$zoom){
  # nền
  $g.FillRectangle((Grad 0 0 0 1024 @(@(0.0,(C '0E1A2B')),@(0.42,(C '1B3A5C')),@(0.58,(C 'E8743B')),@(0.6,(C '141B24')),@(1.0,(C '0A0E14')))),0,0,1024,1024)
  Glow $g 512 600 520 300 'FFC56B' 210
  # mặt đất và đường
  $g.FillRectangle((Grad 0 598 0 1024 @(@(0.0,(C '24303D')),@(1.0,(C '0B1016')))),0,600,1024,424)
  $g.FillPath((Grad 0 600 0 1024 @(@(0.0,(C '4A5866')),@(1.0,(C '1A222B')))),(Poly @(470,600,554,600,980,1024,44,1024)))
  foreach($s in @(@(458,600,470,600,44,1024,-30,1024),@(566,600,554,600,980,1024,1054,1024))){ $g.FillPath((Grad 0 600 0 1024 @(@(0.0,(C 'FFD28A')),@(1.0,(C 'FF9D2E')))),(Poly $s)) }
  $all=$g.Save(); $g.TranslateTransform(512,780); $g.ScaleTransform($zoom,$zoom); $g.TranslateTransform(-512,-780)
  # bóng xe
  Glow $g 512 838 380 60 '000000' 255
  Glow $g 512 838 340 46 '000000' 255
  # lốp
  foreach($x in 236,690){ $g.FillPath((New-Object Drawing.SolidBrush (C '0A0D11')),(Round $x 720 98 118 26)) }
  # cabin
  $cab=Curve (Mirror @(272,530,328,412,372,370,450,356)) 0.22
  $g.FillPath((Grad 0 352 0 540 @(@(0.0,(C 'FFFFFF')),@(1.0,(C 'C9D3DD')))),$cab)
  $g.FillPath((Grad 0 384 0 520 @(@(0.0,(C '16222F')),@(0.6,(C '2C4A66')),@(1.0,(C '5C86A8')))),(Curve (Mirror @(316,522,360,428,392,400,452,389)) 0.18))
  $clip=$g.Save(); $g.SetClip((Curve (Mirror @(316,522,360,428,392,400,452,389)) 0.18)); $g.FillPath((New-Object Drawing.SolidBrush (C 'FFFFFF' 34)),(Poly @(420,380,520,380,430,530,330,530))); $g.Restore($clip)
  # gương
  foreach($m in 0,1){ $x= if($m){746}else{204}; $g.FillPath((Grad 0 486 0 536 @(@(0.0,(C 'FFFFFF')),@(1.0,(C 'AAB6C2')))),(Round $x 476 74 42 19)) }
  # thân
  $body=Curve (Mirror @(224,770,206,640,240,556,300,516,512,500)) 0.3
  $body=New-Object Drawing.Drawing2D.GraphicsPath; $body.AddBezier(212,740,196,610,236,524,330,512); $body.AddBezier(330,512,430,498,594,498,694,512); $body.AddBezier(694,512,788,524,828,610,812,740); $body.AddBezier(812,740,808,778,790,786,760,786); $body.AddLine(760,786,264,786); $body.AddBezier(264,786,234,786,216,778,212,740); $body.CloseFigure()
  $g.FillPath((Grad 0 500 0 790 @(@(0.0,(C 'FFFFFF')),@(0.45,(C 'E3E9EF')),@(1.0,(C '9FADBA')))),$body)
  # lưới tản nhiệt
  $gr=New-Object Drawing.Drawing2D.GraphicsPath; $gr.AddBezier(388,640,440,630,584,630,636,640); $gr.AddLine(636,640,606,728); $gr.AddBezier(606,728,560,738,464,738,418,728); $gr.CloseFigure()
  $g.FillPath((Grad 0 630 0 740 @(@(0.0,(C '0E141B')),@(1.0,(C '27323D')))),$gr)
  $pen=New-Object Drawing.Pen (C 'FFB547'),9; $pen.StartCap='Round';$pen.EndCap='Round'; $g.DrawLine($pen,430,684,594,684)
  # đèn
  foreach($m in 0,1){ $st=$g.Save(); if($m){ $g.TranslateTransform(1024,0); $g.ScaleTransform(-1,1) }
    Glow $g 296 632 150 110 'FFE2A6' 200
    $h=New-Object Drawing.Drawing2D.GraphicsPath; $h.AddBezier(214,596,262,580,346,606,388,652); $h.AddBezier(388,652,340,680,256,678,214,658); $h.CloseFigure(); $g.FillPath((New-Object Drawing.SolidBrush (C "18212B")),$h)
    $l=New-Object Drawing.Drawing2D.GraphicsPath; $l.AddBezier(232,600,270,596,330,616,366,646); $l.AddBezier(366,646,330,664,262,664,232,648); $l.CloseFigure()
    $g.FillPath((Grad 232 0 366 0 @(@(0.0,(C 'FFFFFF')),@(1.0,(C 'FFD27A')))),$l)
    $g.Restore($st) }
  $g.Restore($all)
}
function New-Bitmap2($n){ $b=New-Object Drawing.Bitmap $n,$n; $g=[Drawing.Graphics]::FromImage($b); $g.SmoothingMode='AntiAlias'; $g.InterpolationMode='HighQualityBicubic'; $g.PixelOffsetMode='HighQuality'; $b,$g }
$master,$g=New-Bitmap2 1024; Draw-Icon $g 1.16; $g.Dispose()
# biểu tượng thường: bo góc, chừa lề 4%
function Legacy($n){ $big,$g=New-Bitmap2 ($n*4); $k=$n*4/1024; $g.ScaleTransform($k,$k); $p=Round 40 40 944 944 210; $tb=New-Object Drawing.TextureBrush $master; $tb.ScaleTransform(944/1024,944/1024); $tb.TranslateTransform(40*1024/944,40*1024/944); $g.FillPath($tb,$p); $pn=New-Object Drawing.Pen (C 'FFFFFF' 40),8; $g.DrawPath($pn,(Round 44 44 936 936 206)); $g.Dispose(); $o,$g=New-Bitmap2 $n; $g.DrawImage($big,0,0,$n,$n); $g.Dispose(); $o }
# Ghi các tệp mipmap của app
$res = "$(Split-Path $PSScriptRoot)\app\src\main\res"; $png = [Drawing.Imaging.ImageFormat]::Png
foreach ($d in @{ mdpi = 48; hdpi = 72; xhdpi = 96; xxhdpi = 144; xxxhdpi = 192 }.GetEnumerator()) { (Legacy $d.Value).Save("$res\mipmap-$($d.Key)\ic_launcher.png", $png) }
# Android 8 trở lên tự cắt hình nên xe phải nhỏ hơn
$wide, $g = New-Bitmap2 1024; Draw-Icon $g 0.96; $g.Dispose()
$art, $g = New-Bitmap2 432; $g.DrawImage($wide, 0, 0, 432, 432); $g.Dispose(); $art.Save("$res\mipmap-xxxhdpi\ic_launcher_art.png", $png)
