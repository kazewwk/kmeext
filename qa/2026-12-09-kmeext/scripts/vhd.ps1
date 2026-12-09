param([string]$File, [string]$Mode = 'tree', [string]$Filter = '')
# Decoder for android.view.ViewHierarchyEncoder streams (cmd window dump-visible-window-views)
Add-Type -TypeDefinition @"
using System; using System.IO; using System.Text; using System.Collections.Generic;
public class VNode { public Dictionary<short,object> P = new Dictionary<short,object>(); public List<VNode> C = new List<VNode>(); }
public class VDec {
  BinaryReader r; public Dictionary<short,string> Names = new Dictionary<short,string>();
  public List<VNode> Roots = new List<VNode>();
  short RS(){ var b=r.ReadBytes(2); return (short)((b[0]<<8)|b[1]); }
  int RI(){ var b=r.ReadBytes(4); return (b[0]<<24)|(b[1]<<16)|(b[2]<<8)|b[3]; }
  public VDec(byte[] data){ r=new BinaryReader(new MemoryStream(data)); }
  object Val(byte t){
    switch((char)t){
      case 'Z': return r.ReadByte()!=0; case 'B': return r.ReadByte(); case 'S': return RS(); case 'I': return RI();
      case 'J': { long hi=(uint)RI(); long lo=(uint)RI(); return (hi<<32)|lo; }
      case 'F': { var b=r.ReadBytes(4); Array.Reverse(b); return BitConverter.ToSingle(b,0); }
      case 'D': { var b=r.ReadBytes(8); Array.Reverse(b); return BitConverter.ToDouble(b,0); }
      case 'R': { int n=(ushort)RS(); return Encoding.UTF8.GetString(r.ReadBytes(n)); }
      case 'M': return Map();
    }
    throw new Exception("bad tag "+t+" at "+r.BaseStream.Position);
  }
  VNode Map(){
    var n=new VNode();
    while(true){
      byte t=r.ReadByte(); if(t!=(byte)'S') throw new Exception("expected key at "+r.BaseStream.Position);
      short k=RS(); if(k==0) return n;
      byte vt=r.ReadByte(); object v=Val(vt);
      if(v is VNode) n.C.Add((VNode)v); else n.P[k]=v;
    }
  }
  public void Parse(){
    while(r.BaseStream.Position<r.BaseStream.Length){
      byte t=r.ReadByte();
      if(t==(byte)'S'){ RS(); byte vt=r.ReadByte(); Val(vt); }
      else if(t==(byte)'M'){ Roots.Add(Map()); }
      else throw new Exception("top tag "+t);
    }
    var idx=Roots[Roots.Count-1];
    foreach(var kv in idx.P){ if(kv.Value is string) Names[kv.Key]=(string)kv.Value; }
    // propertyIndex map stores id->name as key=id, value=name
  }
}
"@ -ErrorAction SilentlyContinue
$d = New-Object VDec (,[IO.File]::ReadAllBytes($File)); $d.Parse()
$rev = @{}; foreach($k in $d.Names.Keys){ $rev[$d.Names[$k]] = $k }
function G($n, [string]$name) { if ($rev.ContainsKey($name) -and $n.P.ContainsKey([int16]$rev[$name])) { $n.P[[int16]$rev[$name]] } else { $null } }
if ($Mode -eq 'names') { $d.Names.Values | Sort-Object; return }
function Walk($n, [int]$depth, [int]$ox, [int]$oy) {
  $cls = G $n 'meta:__name__'; $id = G $n 'id'
  $l = [int](G $n 'layout:left'); $t = [int](G $n 'layout:top')
  $w = [int](G $n 'layout:width'); $h = [int](G $n 'layout:height')
  $sx = [int](G $n 'scrolling:scrollX'); $sy = [int](G $n 'scrolling:scrollY')
  $ty = G $n 'drawing:translationY'; $a = G $n 'drawing:alpha'; $vis = G $n 'misc:visibility'
  if ($null -eq $vis) { $vis = G $n 'getVisibility()' }
  $txt = G $n 'text:text'
  $ax = $ox + $l; $ay = $oy + $t + [int]([double]$ty)
  $short = ($cls -replace '^.*\.','')
  $line = ('{0}{1} id={2} [{3},{4} {5}x{6}] a={7} ty={8} vis={9} sy={10}{11}' -f ('  ' * $depth), $short, $id, $ax, $ay, $w, $h, $a, $ty, $vis, $sy, $(if ($txt) { " txt=`"$txt`"" } else { '' }))
  if (-not $Filter -or $line -match $Filter) { $line }
  foreach ($c in $n.C) { Walk $c ($depth + 1) ($ax - $sx) ($ay - $sy) }
}
Walk $d.Roots[0] 0 0 0

