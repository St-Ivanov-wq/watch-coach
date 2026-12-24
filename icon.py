from PIL import Image, ImageDraw
def draw(S,launcher):
    n=S*4; i=Image.new('RGBA',(n,n),(0,0,0,0)); d=ImageDraw.Draw(i); u=n/24
    r=lambda a,b,c,e,q,f: d.rounded_rectangle([a*u,b*u,c*u,e*u],q*u,fill=f)
    if launcher: r(0,0,24,24,5.5,'#18212a')
    f='#f5c542' if launcher else 'white'
    r(8.7,3,15.3,21,1.2,f); r(6.3,6.3,17.7,17.7,3,f)
    hole='#18212a' if launcher else (0,0,0,0); r(7.7,7.7,16.3,16.3,1.9,hole)
    d.line([(12*u,9.5*u),(12*u,12.3*u),(14*u,13.6*u)],fill=f,width=int(1.3*u),joint='curve')
    return i.resize((S,S),Image.LANCZOS)
import os
os.makedirs('res/drawable-xxxhdpi',exist_ok=True)
draw(192,True).save('res/drawable-xxxhdpi/icon.png'); draw(96,False).save('res/drawable-xxxhdpi/stat.png')
