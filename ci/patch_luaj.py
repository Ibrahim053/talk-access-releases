import re,sys
R=sys.argv[1]+'/org/luaj/vm2/'
def ed(f,subs):
    p=R+f; s=open(p,encoding='utf-8',errors='surrogateescape').read().replace('\r\n','\n')
    for a,b in subs:
        assert s.count(a)==1,(f,s.count(a),a[:80]); s=s.replace(a,b)
    open(p,'w',encoding='utf-8',errors='surrogateescape').write(s)
ARGS="((b=i>>>23)>0xff? k[b&0x0ff]: stack[b]), ((c=(i>>14)&0x1ff)>0xff? k[c&0x0ff]: stack[c])"
ed('Lua.java',[
('	public static final int NUM_OPCODES	= OP_EXTRAARG + 1;','''	/* Talk Access: operators of Lua 5.3 */
	public static final int OP_IDIV = 40;
	public static final int OP_BAND = 41;
	public static final int OP_BOR = 42;
	public static final int OP_BXOR = 43;
	public static final int OP_SHL = 44;
	public static final int OP_SHR = 45;

	public static final int NUM_OPCODES	= OP_SHR + 1;'''),
('(iAx),		/* OP_EXTRAARG */\n','(iAx),		/* OP_EXTRAARG */\n'+''.join('		 (0<<7) | (1<<6) | (OpArgK<<4) | (OpArgK<<2) | (iABC),		/* %s */\n'%o for o in ['OP_IDIV','OP_BAND','OP_BOR','OP_BXOR','OP_SHL','OP_SHR'])),
])
ed('LuaClosure.java',[
('				case Lua.OP_POW: /*','''				case Lua.OP_IDIV:
				case Lua.OP_BAND:
				case Lua.OP_BOR:
				case Lua.OP_BXOR:
				case Lua.OP_SHL:
				case Lua.OP_SHR:
					stack[a] = Arith53.apply(i&0x3f, '''+ARGS+''');
					continue;

				case Lua.OP_POW: /*'''),
])
open(R+'Arith53.java','w').write('''package org.luaj.vm2;

/** Talk Access: integer division and the bitwise operators of Lua 5.3. */
final class Arith53 {

	private Arith53() {}

	static LuaValue apply(int op, LuaValue a, LuaValue b) {
		if (op == Lua.OP_IDIV) {
			double divisor = b.checkdouble();
			double result = Math.floor(a.checkdouble() / divisor);
			return LuaValue.valueOf(result);
		}
		long x = toLong(a);
		long y = toLong(b);
		long r;
		switch (op) {
		case Lua.OP_BAND: r = x & y; break;
		case Lua.OP_BOR: r = x | y; break;
		case Lua.OP_BXOR: r = x ^ y; break;
		case Lua.OP_SHL: r = shift(x, y); break;
		default: r = shift(x, -y); break;
		}
		return LuaValue.valueOf((double) r);
	}

	private static long toLong(LuaValue v) {
		double d = v.checkdouble();
		if (d != Math.rint(d))
			throw new LuaError("number has no integer representation");
		return (long) d;
	}

	private static long shift(long x, long n) {
		if (n <= -64 || n >= 64)
			return 0;
		return n >= 0 ? x << n : x >>> -n;
	}
}
''')
ops=[('IDIV','15'),('BAND','16'),('BOR','17'),('BXOR','18'),('SHL','19'),('SHR','20')]
ed('compiler/FuncState.java',[
('			return false;\n		if ((op == OP_DIV','			return false;\n		if (op >= Lua.OP_IDIV)\n			return false;\n		if ((op == OP_DIV'),
('		case LexState.OPR_POW: {\n',''.join('		case LexState.OPR_%s:\n'%o for o,_ in ops)+'		case LexState.OPR_POW: {\n'),
('		case LexState.OPR_EQ:\n			this.codecomp',''.join('		case LexState.OPR_%s:\n			this.codearith(Lua.OP_%s, e1, e2, line);\n			break;\n'%(o,o) for o,_ in ops)+'		case LexState.OPR_EQ:\n			this.codecomp'),
])
s=open(R+'compiler/FuncState.java').read()
if 'import org.luaj.vm2.Lua;' not in s:
    s=s.replace('import org.luaj.vm2.LocVars;','import org.luaj.vm2.LocVars;\nimport org.luaj.vm2.Lua;',1); assert 'import org.luaj.vm2.Lua;' in s
    open(R+'compiler/FuncState.java','w').write(s)
ed('lib/StringLib.java',[('LuaString s = args.checkstring( arg );\n								if ( fdsc','LuaString s = args.arg( arg ).isstring()? args.checkstring( arg ): valueOf( args.arg( arg ).tojstring() );\n								if ( fdsc')])
ed('compiler/LexState.java',[
('	  OPR_NOBINOPR=15;','	  OPR_IDIV=15, OPR_BAND=16, OPR_BOR=17, OPR_BXOR=18, OPR_SHL=19, OPR_SHR=20,\n	  OPR_NOBINOPR=21;'),
('OPR_LEN=2, OPR_NOUNOPR=3;','OPR_LEN=2, OPR_NOUNOPR=3, OPR_BNOT=4;'),
('"<string>", "<eof>",\n','"<string>", "//", "<<", ">>",\n'),
('TK_STRING=289;','TK_STRING=289,\n		TK_IDIV=290, TK_SHL=291, TK_SHR=292;'),
("			|| (c == '_');\n","			|| (c == '_') || c >= 0x80;\n"),
("""		return (c >= 'a' && c <= 'z')
			|| (c >= 'A' && c <= 'Z');""","""		return (c >= 'a' && c <= 'z')
			|| (c >= 'A' && c <= 'Z') || c >= 0x80;"""),
('L.newTString(new String(chars, offset, len))','L.newTString(LuaString.valueOf(chars, offset, len))'),
("""				if (current != '=')
					return '<';
""","""				if (current == '<') {
					nextChar();
					return TK_SHL;
				}
				if (current != '=')
					return '<';
"""),
("""				if (current != '=')
					return '>';
""","""				if (current == '>') {
					nextChar();
					return TK_SHR;
				}
				if (current != '=')
					return '>';
"""),
("			case '~': {\n","""			case '!': {
				nextChar();
				if (current != '=')
					return TK_NOT;
				nextChar();
				return TK_NE;
			}
			case '&': {
				nextChar();
				if (current != '&')
					return '&';
				nextChar();
				return TK_AND;
			}
			case '|': {
				nextChar();
				if (current != '|')
					return '|';
				nextChar();
				return TK_OR;
			}
			case '/': {
				nextChar();
				if (current != '/')
					return '/';
				nextChar();
				return TK_IDIV;
			}
			case '~': {
"""),
("		        case 'z': {","""		        case 'u': {
		              readutf8esc();
		              continue;
		        }
		        case 'z': {"""),
("	int readhexaesc() {","""	/* \\\\u{XXX} */
	void readutf8esc() {
		nextChar();
		if (current != '{')
			lexerror("missing '{' in \\\\\\\\u{xxxx}", TK_STRING);
		nextChar();
		int code = 0;
		while (isxdigit(current)) {
			code = code * 16 + hexvalue(current);
			if (code > 0x10FFFF)
				lexerror("UTF-8 value too large", TK_STRING);
			nextChar();
		}
		if (current != '}')
			lexerror("missing '}' in \\\\\\\\u{xxxx}", TK_STRING);
		nextChar();
		LuaString bytes = LuaValue.valueOf(new String(Character.toChars(code)));
		for (int i = 0; i < bytes.length(); i++)
			save(bytes.luaByte(i));
	}

	int readhexaesc() {""".replace('\\\\\\\\','\\\\').replace('/* \\\\u','/* \\\\ u')),
("		case '-':\n			return OPR_MINUS;","		case '-':\n			return OPR_MINUS;\n		case '~':\n			return OPR_BNOT;"),
("		case TK_CONCAT:\n			return OPR_CONCAT;","""		case TK_CONCAT:
			return OPR_CONCAT;
		case TK_IDIV:
			return OPR_IDIV;
		case '&':
			return OPR_BAND;
		case '|':
			return OPR_BOR;
		case '~':
			return OPR_BXOR;
		case TK_SHL:
			return OPR_SHL;
		case TK_SHR:
			return OPR_SHR;"""),
# priorities of Lua 5.3
("""new Priority(6, 6), new Priority(6, 6), new Priority(7, 7), new Priority(7, 7), new Priority(7, 7),""","""new Priority(10, 10), new Priority(10, 10), new Priority(11, 11), new Priority(11, 11), new Priority(11, 11),"""),
("new Priority(10, 9), new Priority(5, 4), ","new Priority(14, 13), new Priority(9, 8), "),
("new Priority(2, 2), new Priority(1, 1)                   /* logical (and/or) */","""new Priority(2, 2), new Priority(1, 1),                  /* logical (and/or) */
	   new Priority(11, 11), new Priority(6, 6), new Priority(4, 4), new Priority(5, 5),  /* idiv band bor bxor */
	   new Priority(7, 7), new Priority(7, 7)                   /* shifts */"""),
("UNARY_PRIORITY	= 8;","UNARY_PRIORITY	= 12;"),
("			fs.prefix(uop, v, line);","""			if (uop == OPR_BNOT) {
				expdesc ones = new expdesc();
				ones.init(VKNUM, 0);
				ones.u.setNval(LuaInteger.valueOf(-1));
				fs.infix(OPR_BXOR, v);
				fs.posfix(OPR_BXOR, v, ones, line);
			} else
				fs.prefix(uop, v, line);"""),
("		default: {\n			this.suffixedexp(v);\n			return;","""		default: {
			if (isword("lambda") && (nexttoken() == '(' || lookahead.token == TK_NAME || lookahead.token == ':')) {
				lambda(v);
				return;
			}
			this.suffixedexp(v);
			return;"""),
("	boolean block_follow (boolean withuntil) {\n","""	/* Talk Access: words of the extended syntax. They stay usable as names. */
	private int switchdepth = 0;
	private static final LuaString CONTINUE_LABEL = LuaValue.valueOf("(continue)");

	boolean isword(String word) {
		return t.token == TK_NAME && t.seminfo.ts.tojstring().equals(word);
	}

	int nexttoken() {
		if (lookahead.token == TK_EOS)
			lookahead();
		return lookahead.token;
	}

	/* true when the current word starts a statement of the extended syntax */
	boolean isstatword(String word) {
		if (!isword(word))
			return false;
		switch (nexttoken()) {
		case '=': case '.': case ',': case '[': case ':':
			return false;
		default:
			return true;
		}
	}

	/* lambda(params):exp */
	void lambda(expdesc e) {
		FuncState new_fs = new FuncState();
		BlockCnt bl = new BlockCnt();
		int line = linenumber;
		next(); /* skip LAMBDA */
		new_fs.f = addprototype();
		new_fs.f.linedefined = line;
		open_func(new_fs, bl);
		if (testnext('(')) {
			parlist();
			checknext(')');
		} else if (t.token == TK_NAME) {
			int nparams = 0;
			do {
				new_localvar(str_checkname());
				++nparams;
			} while (testnext(','));
			adjustlocalvars(nparams);
			new_fs.f.numparams = new_fs.nactvar;
			new_fs.reserveregs(new_fs.nactvar);
		}
		if (testnext('='))
			checknext('>');
		else
			checknext(':');
		expdesc value = new expdesc();
		expr(value);
		new_fs.ret(new_fs.exp2anyreg(value), 1);
		new_fs.f.lastlinedefined = linenumber;
		codeclosure(e);
		close_func();
	}

	/* resolves the pending `continue' statements at the end of a loop body */
	void continuelabel() {
		for (int i = fs.bl.firstgoto; i < dyd.n_gt; i++) {
			if (dyd.gt[i].name.eq_b(CONTINUE_LABEL)) {
				int l = newlabelentry(dyd.label=grow(dyd.label, dyd.n_label+1), dyd.n_label++, CONTINUE_LABEL, linenumber, fs.getlabel());
				dyd.label[l].nactvar = fs.bl.nactvar;
				findgotos(dyd.label[l]);
				return;
			}
		}
	}

	void loopblock() {
		BlockCnt bl = new BlockCnt();
		fs.enterblock(bl, false);
		int depth = switchdepth;
		switchdepth = 0;
		statlist();
		switchdepth = depth;
		continuelabel();
		fs.leaveblock();
	}

	void continuestat() {
		int pc = fs.jump();
		int g = newlabelentry(dyd.gt=grow(dyd.gt, dyd.n_gt+1), dyd.n_gt++, CONTINUE_LABEL, linenumber, pc);
		next(); /* skip CONTINUE */
		findlabel(g);
	}

	/* switch exp [do] { case exp {`,' exp} [then] block } [default block] end */
	void switchstat(int line) {
		BlockCnt bl = new BlockCnt();
		IntPtr escapelist = new IntPtr(NO_JUMP);
		next(); /* skip SWITCH */
		fs.enterblock(bl, false);
		new_localvarliteral("(switch)");
		expdesc subject = new expdesc();
		expr(subject);
		fs.exp2nextreg(subject);
		adjustlocalvars(1);
		int reg = fs.freereg - 1;
		testnext(TK_DO);
		switchdepth++;
		while (testnext(';'));
		while (isword("case")) {
			next(); /* skip CASE */
			expdesc v = switchtest(reg);
			while (testnext(',')) {
				fs.infix(OPR_OR, v);
				fs.posfix(OPR_OR, v, switchtest(reg), linenumber);
			}
			testnext(TK_THEN);
			fs.goiftrue(v);
			block();
			fs.concat(escapelist, fs.jump());
			fs.patchtohere(v.f.i);
		}
		if (isword("default")) {
			next();
			testnext(TK_THEN);
			block();
		} else if (testnext(TK_ELSE))
			block();
		switchdepth--;
		check_match(TK_END, TK_DO, line);
		fs.patchtohere(escapelist.i);
		fs.leaveblock();
	}

	expdesc switchtest(int reg) {
		expdesc v = new expdesc();
		expdesc other = new expdesc();
		v.init(VLOCAL, reg);
		fs.infix(OPR_EQ, v);
		expr(other);
		fs.posfix(OPR_EQ, v, other, linenumber);
		return v;
	}

	boolean block_follow (boolean withuntil) {
		if (switchdepth > 0 && (isword("case") || isword("default")))
			return true;
"""),
("""		this.checknext(TK_DO);
		this.block();
		fs.patchlist(fs.jump(), whileinit);""","""		this.testnext(TK_DO);
		this.loopblock();
		fs.patchlist(fs.jump(), whileinit);"""),
("""		this.statlist();
		this.check_match(TK_UNTIL""","""		int depth = switchdepth;
		switchdepth = 0;
		this.statlist();
		switchdepth = depth;
		continuelabel();
		this.check_match(TK_UNTIL"""),
("""		this.checknext(TK_DO);
		prep""","""		this.testnext(TK_DO);
		prep"""),
("""		fs.reserveregs(nvars);
		this.block();""","""		fs.reserveregs(nvars);
		this.loopblock();"""),
("		this.checknext(TK_THEN);","		this.testnext(TK_THEN);"),
("""		this.parlist();
		this.checknext(')');
		this.statlist();""","""		this.parlist();
		this.checknext(')');
		int depth = switchdepth;
		switchdepth = 0;
		this.statlist();
		switchdepth = depth;"""),
("		default: {\n			this.exprstat();","""		default: {
			if (isstatword("continue") && lookahead.token != '(') {
				continuestat();
				break;
			}
			if (isstatword("switch")) {
				switchstat(line);
				break;
			}
			this.exprstat();"""),
])
p=R+'lib/CoroutineLib.java'; s=open(p).read()
s=re.sub(r'\bnew yield\(','new yield_(',s); s=s.replace('final class yield extends','final class yield_ extends').replace('new yield(','new yield_(')
open(p,'w').write(s)
