package dev.microvoxel.worldgen.cave;

import java.util.ArrayList;
import java.util.List;
import dev.microvoxel.entity.PostureMath;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.worldgen.NativeWorldgen;
import dev.microvoxel.worldgen.cliff.CliffRelief;

/** A three-dimensional fracture ribbon, with coherent facets around a traversable rotated-body core. */
public final class SubmergedPassage {
	public static final int SPACING = 32;
	/**
	 * Room kept around the swept body: enough that every quarter cell the body is in is opened whole, all eight of
	 * its eighth cells being within a sixteenth of its centre. A block left with some of each quarter is not cut.
	 */
	static final double CLEARANCE = .18 + 1 / 16.0;
	public record Point(double x, double y, double z) {
		public Point add(Point p) { return new Point(x + p.x, y + p.y, z + p.z); }
		public Point subtract(Point p) { return new Point(x - p.x, y - p.y, z - p.z); }
		public Point scale(double s) { return new Point(x * s, y * s, z * s); }
		public double dot(Point p) { return x * p.x + y * p.y + z * p.z; }
		public Point cross(Point p) { return new Point(y*p.z-z*p.y, z*p.x-x*p.z, x*p.y-y*p.x); }
		public double length() { return Math.sqrt(dot(this)); }
		public Point unit() { return scale(1 / length()); }
		public PostureMath.Vector vector() { return new PostureMath.Vector(x, y, z); }
	}
	public record Node(int tileX, int tileZ, int y, double x, double z) {
		public Point center() { return new Point(x, y + .5, z); }
	}
	public record Section(Point center, Point right, Point up, Point forward, double width, double aperture, double along, PostureMath.Size body) {
		public Section(Point center, Point right, Point up, Point forward, double width, double aperture, double along) {
			this(center,right,up,forward,width,aperture,along,PostureMath.size(new PostureMath.Frame(right.vector(),up.vector(),forward.vector())));
		}
		public Point extent() {
			var s = body();
			return new Point(Math.max(Math.abs(right.x)*width + Math.abs(up.x)*(aperture+.18), s.x()/2+CLEARANCE),
					Math.max(Math.abs(right.y)*width + Math.abs(up.y)*(aperture+.18), s.y()/2+CLEARANCE),
					Math.max(Math.abs(right.z)*width + Math.abs(up.z)*(aperture+.18), s.z()/2+CLEARANCE));
		}
	}
	public record Plan(Node from, Node to, List<Section> sections, long salt) {
		public Plan { sections = List.copyOf(sections); }
		public List<Point> spine() { return sections.stream().map(Section::center).toList(); }
		public double minX() { return Prepared.of(this).minX; }
		public double maxX() { return Prepared.of(this).maxX; }
		public double minY() { return Prepared.of(this).minY; }
		public double maxY() { return Prepared.of(this).maxY; }
		public double minZ() { return Prepared.of(this).minZ; }
		public double maxZ() { return Prepared.of(this).maxZ; }
		public double length() { return sections.get(sections.size() - 1).along; }
		public boolean intersects(int x, int z) {
			Prepared p = Prepared.of(this);
			return p.maxX > x && p.minX < x + 16 && p.maxZ > z && p.minZ < z + 16;
		}
		public boolean opens(double x, double y, double z) {
			for (Segment seg : Prepared.of(this).segments) {
				if (seg.opens(x, y, z)) return true;
			}
			return false;
		}
		/** The eighth cells of a block that the fracture opens, as the layers of {@link TerrainFine}; null if none. */
		public long[] fine(int x,int y,int z) {
			if (NativeWorldgen.available()) {
				PreparedState state = PREPARED.get();
				Prepared prep = state.get(this);
				if (prep.segments.length == 0) return null;
				if (NativeWorldgen.submergedFine(prep.segData, prep.segments.length, salt, x, y, z, state.outLayers)) {
					return state.outLayers.clone();
				}
				return null;
			}
			return fineJava(x, y, z);
		}

		/**
		 * Chunk-batched fine evaluation: evaluates {@code blockCount} candidate blocks ({@code coordsXYZ[3*b..3*b+2]})
		 * in a single native JNI call with one-time segment transfer and batch AABB culling.
		 *
		 * @return number of non-empty blocks written into {@code outIndices[0..hits-1]} and {@code outLayers[0..hits*8-1]}
		 */
		public int fineBatch(int[] coordsXYZ, int blockCount, long[] outLayers, int[] outIndices) {
			if (blockCount <= 0) return 0;
			PreparedState state = PREPARED.get();
			Prepared prep = state.get(this);
			if (prep.segments.length == 0) return 0;
			if (NativeWorldgen.available()) {
				return NativeWorldgen.submergedFineBatch(prep.segData, prep.segments.length, salt,
						coordsXYZ, blockCount, outLayers, outIndices);
			}
			int hits = 0;
			for (int b = 0; b < blockCount; b++) {
				long[] layers = fineJava(coordsXYZ[b * 3], coordsXYZ[b * 3 + 1], coordsXYZ[b * 3 + 2]);
				if (layers != null) {
					outIndices[hits] = b;
					System.arraycopy(layers, 0, outLayers, hits * TerrainFine.SIZE, TerrainFine.SIZE);
					hits++;
				}
			}
			return hits;
		}

		public long[] fineJava(int x, int y, int z) {
			// Only segments that reach a cell can open any of it: first those of the block, then those of each quarter.
			PreparedState state = PREPARED.get();
			Prepared prep = state.get(this);
			int nearCount = prep.near(x + .5, y + .5, z + .5, BLOCK_RADIUS, state);
			if (nearCount == 0) return null;
			Segment[] near = state.near;
			Segment[] close = state.close;
			int size=TerrainFine.SIZE;
			Segment last=null;
			long[] layers=null;
			for(int qy=0;qy<4;qy++)for(int qz=0;qz<4;qz++)for(int qx=0;qx<4;qx++) {
				double qpx = x+(qx+.5)/4, qpy = y+(qy+.5)/4, qpz = z+(qz+.5)/4;
				int n=0;
				for (int ni = 0; ni < nearCount; ni++) {
					Segment g = near[ni];
					if (g.reaches(qpx, qpy, qpz)) close[n++] = g;
				}
				if(n==0)continue;
				for(int e=0;e<8;e++) {
					int ex=qx*2+(e&1),ey=qy*2+(e>>1&1),ez=qz*2+(e>>2);
					double px = x+(ex+.5)/size, py = y+(ey+.5)/size, pz = z+(ez+.5)/size;
					// The segment that opened the last eighth most often opens the next one too.
					boolean open=last!=null && last.opens(px, py, pz);
					for(int k=0;k<n && !open;k++) if(close[k]!=last && close[k].opens(px, py, pz)) { open=true; last=close[k]; }
					if(open) {
						if(layers==null)layers=new long[size];
						layers[ey]|=1L<<TerrainFine.index(ex,ez);
					}
				}
			}
			return layers;
		}
	}
	private static final double BLOCK_RADIUS = Math.sqrt(3) / 2;
	private static final ThreadLocal<PreparedState> PREPARED = ThreadLocal.withInitial(PreparedState::new);
	private static final class PreparedState {
		final Prepared[] ring = new Prepared[4];
		Segment[] near = new Segment[32];
		Segment[] close = new Segment[32];
		final long[] outLayers = new long[TerrainFine.SIZE];
		Prepared get(Plan plan) {
			for (int i = 0; i < ring.length; i++) {
				if (ring[i] != null && ring[i].plan == plan) {
					if (i > 0) {
						Prepared hit = ring[i];
						System.arraycopy(ring, 0, ring, 1, i);
						ring[0] = hit;
					}
					return ring[0];
				}
			}
			Prepared created = new Prepared(plan);
			System.arraycopy(ring, 0, ring, 1, ring.length - 1);
			ring[0] = created;
			return created;
		}
		void ensureCapacity(int n) {
			if (near.length < n) {
				near = new Segment[n];
				close = new Segment[n];
			}
		}
	}
	private static final class Prepared {
		final Plan plan;
		final double minX, maxX, minY, maxY, minZ, maxZ;
		final Segment[] segments;
		final double[] segData;
		Prepared(Plan plan) {
			this.plan = plan;
			double mnX = Double.POSITIVE_INFINITY, mxX = Double.NEGATIVE_INFINITY;
			double mnY = Double.POSITIVE_INFINITY, mxY = Double.NEGATIVE_INFINITY;
			double mnZ = Double.POSITIVE_INFINITY, mxZ = Double.NEGATIVE_INFINITY;
			for (Section s : plan.sections) {
				Point e = s.extent();
				mnX = Math.min(mnX, s.center.x - e.x - .4);
				mxX = Math.max(mxX, s.center.x + e.x + .4);
				mnY = Math.min(mnY, s.center.y - e.y - .4);
				mxY = Math.max(mxY, s.center.y + e.y + .4);
				mnZ = Math.min(mnZ, s.center.z - e.z - .4);
				mxZ = Math.max(mxZ, s.center.z + e.z + .4);
			}
			this.minX = mnX; this.maxX = mxX;
			this.minY = mnY; this.maxY = mxY;
			this.minZ = mnZ; this.maxZ = mxZ;
			int count = Math.max(0, plan.sections.size() - 1);
			this.segments = new Segment[count];
			this.segData = new double[count * NativeWorldgen.SUBMERGED_STRIDE];
			for (int i = 0; i < count; i++) {
				Segment seg = new Segment(plan.sections.get(i), plan.sections.get(i + 1), plan.salt);
				this.segments[i] = seg;
				int base = i * NativeWorldgen.SUBMERGED_STRIDE;
				segData[base] = seg.a.center.x; segData[base + 1] = seg.a.center.y; segData[base + 2] = seg.a.center.z;
				segData[base + 3] = seg.line.x; segData[base + 4] = seg.line.y; segData[base + 5] = seg.line.z;
				segData[base + 6] = seg.minX; segData[base + 7] = seg.minY; segData[base + 8] = seg.minZ;
				segData[base + 9] = seg.maxX; segData[base + 10] = seg.maxY; segData[base + 11] = seg.maxZ;
				segData[base + 12] = seg.a.up.x; segData[base + 13] = seg.a.up.y; segData[base + 14] = seg.a.up.z;
				segData[base + 15] = seg.b.up.x; segData[base + 16] = seg.b.up.y; segData[base + 17] = seg.b.up.z;
				segData[base + 18] = seg.a.right.x; segData[base + 19] = seg.a.right.y; segData[base + 20] = seg.a.right.z;
				segData[base + 21] = seg.b.right.x; segData[base + 22] = seg.b.right.y; segData[base + 23] = seg.b.right.z;
				segData[base + 24] = seg.a.forward.x; segData[base + 25] = seg.a.forward.y; segData[base + 26] = seg.a.forward.z;
				segData[base + 27] = seg.length2;
				segData[base + 28] = seg.cx; segData[base + 29] = seg.cy; segData[base + 30] = seg.cz;
				segData[base + 31] = seg.cornerReachSq;
				segData[base + 32] = seg.reach;
				segData[base + 33] = seg.reachSq;
				segData[base + 34] = seg.sqrtCornerPlusEighths;
				segData[base + 35] = seg.withinBlockSq;
				segData[base + 36] = seg.thick; segData[base + 37] = seg.wide;
				segData[base + 38] = seg.turnUp; segData[base + 39] = seg.turnRight;
				segData[base + 40] = seg.a.along; segData[base + 41] = seg.b.along;
				segData[base + 42] = seg.a.width; segData[base + 43] = seg.b.width;
				segData[base + 44] = seg.a.aperture; segData[base + 45] = seg.b.aperture;
			}
		}
		static Prepared of(Plan plan) { return PREPARED.get().get(plan); }
		int near(double cx, double cy, double cz, double radius, PreparedState state) {
			state.ensureCapacity(segments.length);
			Segment[] out = state.near;
			int n = 0;
			double box = 2.8 + radius;
			for (Segment g : segments) {
				if (cx < g.minX - box || cx > g.maxX + box
						|| cy < g.minY - box || cy > g.maxY + box
						|| cz < g.minZ - box || cz > g.maxZ + box) continue;
				if (g.offsetDist2(cx, cy, cz) <= g.withinBlockSq) out[n++] = g;
			}
			return n;
		}
	}
	/** The segment between two sections, with what every point is tested against worked out once. */
	private static final class Segment {
		/** How far the eighths of a quarter are from its centre, with room for rounding. */
		private static final double EIGHTHS=Math.sqrt(3)/16+1e-6;
		final Section a,b;
		final Point line;
		final double minX, maxX, minY, maxY, minZ, maxZ;
		final double length2,cx,cy,cz,corner,reach,reachSq,cornerReachSq,sqrtCornerPlusEighths,thick,wide,turnUp,turnRight,withinBlockSq;
		final long salt;
		Segment(Section a,Section b,long salt) {
			this.a=a; this.b=b; this.salt=salt;
			this.minX = Math.min(a.center.x, b.center.x);
			this.maxX = Math.max(a.center.x, b.center.x);
			this.minY = Math.min(a.center.y, b.center.y);
			this.maxY = Math.max(a.center.y, b.center.y);
			this.minZ = Math.min(a.center.z, b.center.z);
			this.maxZ = Math.max(a.center.z, b.center.z);
			line=b.center.subtract(a.center); length2=line.dot(line);
			var sa=a.body(); var sb=b.body();
			cx=Math.max(sa.x(),sb.x())/2+CLEARANCE; cy=Math.max(sa.y(),sb.y())/2+CLEARANCE; cz=Math.max(sa.z(),sb.z())/2+CLEARANCE;
			corner=cx*cx+cy*cy+cz*cz; reach=reach(a,b);
			reachSq=reach*reach; cornerReachSq=corner*(1+1e-9);
			sqrtCornerPlusEighths=Math.sqrt(corner)+EIGHTHS;
			double within=Math.max(reach,Math.sqrt(corner))+BLOCK_RADIUS;
			withinBlockSq=within*within;
			// Turning the frames between sections only shortens them: past the crack's thickest or widest along them, a point is
			// out of it however they turn.
			thick=Math.max(a.aperture,b.aperture)+.19+1e-6; wide=Math.max(a.width,b.width)+.16+1e-6;
			// How fast the frames turn as a point moves along.
			turnUp=b.up.subtract(a.up).length()/Math.sqrt(length2); turnRight=b.right.subtract(a.right).length()/Math.sqrt(length2);
		}
		double along(double px, double py, double pz) {
			return dev.microvoxel.MathCompat.clamp(((px - a.center.x) * line.x + (py - a.center.y) * line.y + (pz - a.center.z) * line.z) / length2, 0, 1);
		}
		double offsetDist2(double px, double py, double pz) {
			double t = along(px, py, pz);
			double dx = px - (a.center.x + line.x * t);
			double dy = py - (a.center.y + line.y * t);
			double dz = pz - (a.center.z + line.z * t);
			return dx * dx + dy * dy + dz * dz;
		}
		/**
		 * Whether some eighth of the quarter about that centre may be opened. Neither the offset nor the frames move
		 * faster than the eighths do from it, nor the frames faster than they turn; a quarter is passed over only
		 * where all of its eighths are out of both the swept box and the crack.
		 */
		boolean reaches(double qx, double qy, double qz) {
			double t = along(qx, qy, qz), s = 1 - t;
			double dx = qx - (a.center.x + line.x * t);
			double dy = qy - (a.center.y + line.y * t);
			double dz = qz - (a.center.z + line.z * t);
			double far = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (far <= sqrtCornerPlusEighths) return true;
			return !(far > reach + EIGHTHS
					|| Math.abs(dx * (a.up.x * s + b.up.x * t) + dy * (a.up.y * s + b.up.y * t) + dz * (a.up.z * s + b.up.z * t)) > thick + EIGHTHS * (1 + far * turnUp)
					|| Math.abs(dx * (a.right.x * s + b.right.x * t) + dy * (a.right.y * s + b.right.y * t) + dz * (a.right.z * s + b.right.z * t)) > wide + EIGHTHS * (1 + far * turnRight)
					|| Math.abs(dx * a.forward.x + dy * a.forward.y + dz * a.forward.z) > .85 + EIGHTHS);
		}
		/** Whether the segment opens a point. Never farther from it than its reach or its swept box. */
		boolean opens(double x, double y, double z) {
			if (x < minX - 2.8 || x > maxX + 2.8 || y < minY - 2.8 || y > maxY + 2.8 || z < minZ - 2.8 || z > maxZ + 2.8) return false;
			double t = along(x, y, z);
			double dx = x - (a.center.x + line.x * t);
			double dy = y - (a.center.y + line.y * t);
			double dz = z - (a.center.z + line.z * t);
			double d2 = dx * dx + dy * dy + dz * dz;
			// Intersect the whole swept box, not only the Euclidean nearest point on the line.
			// At a diagonal, the nearest point can miss a corner of the world-aligned torso. No corner is farther than its diagonal.
			if (d2 <= cornerReachSq && core(x - a.center.x, y - a.center.y, z - a.center.z, line.x, line.y, line.z, cx, cy, cz)) return true;
			if (d2 > reachSq) return false;
			double fwd = dx * a.forward.x + dy * a.forward.y + dz * a.forward.z;
			if (Math.abs(fwd) > .85) return false;
			double s = 1 - t;
			double ux = a.up.x * s + b.up.x * t, uy = a.up.y * s + b.up.y * t, uz = a.up.z * s + b.up.z * t;
			if (Math.abs(dx * ux + dy * uy + dz * uz) >= thick) return false;
			double rx = a.right.x * s + b.right.x * t, ry = a.right.y * s + b.right.y * t, rz = a.right.z * s + b.right.z * t;
			if (Math.abs(dx * rx + dy * ry + dz * rz) > wide) return false;
			double invR = 1 / Math.sqrt(rx * rx + ry * ry + rz * rz);
			double invU = 1 / Math.sqrt(ux * ux + uy * uy + uz * uz);
			double r = dx * (rx * invR) + dy * (ry * invR) + dz * (rz * invR);
			double u = dx * (ux * invU) + dy * (uy * invU) + dz * (uz * invU);
			double along = mix(a.along, b.along, t);
			double w = mix(a.width, b.width, t) + .16 * facet(along / 3.1, salt + 6);
			if (Math.abs(r) > w) return false;
			// Large lenticular crack and connected facets; no independent per-cell noise.
			double offset = .11 * facet(along / 2.7 + r / 2.2, salt + 8);
			double h = mix(a.aperture, b.aperture, t) * (1 - .46 * Math.pow(Math.abs(r) / w, 1.3));
			h += .08 * facet(along / 1.9 - r / 1.7, salt + 9);
			return Math.abs(u - offset) < h;
		}
	}
	private SubmergedPassage() { }

	/** Past the crack's widest, thickest and its .85 along a segment, with a tenth more for the frames between sections. */
	private static double reach(Section a,Section b) {
		double w=Math.max(a.width,b.width)+.16,u=Math.max(a.aperture,b.aperture)+.08+.11;
		return 1.1*Math.sqrt(w*w+u*u+.85*.85);
	}

	/** Endpoint order and the transported fracture frame are independent of chunk generation order. */
	public static Plan connect(Node first, Node second, long seed) {
		Node a=first,b=second;
		if(compare(a,b)>0) { a=second; b=first; }
		Point start=a.center(), end=b.center(), delta=end.subtract(start);
		double length=delta.length();
		if(length<4) throw new IllegalArgumentException("Chambers too close");
		long salt=CliffRelief.hash(a.tileX,a.y,a.tileZ,seed ^ CliffRelief.hash(b.tileX,b.y,b.tileZ,301));
		Point tangent=delta.unit();
		Point side=Math.hypot(delta.x,delta.z)<.1 ? new Point(1,0,0) : new Point(delta.z,0,-delta.x).unit();
		Point rise=tangent.cross(side).unit();
		List<Point> controls=new ArrayList<>(); controls.add(start);
		for(int i=1;i<4;i++) {
			double t=i/4.0;
			controls.add(start.add(delta.scale(t)).add(side.scale(facet(i*.83,salt)*Math.min(5.5,length*.15)))
					.add(rise.scale(facet(i*.91,salt+1)*Math.min(5,length*.14))));
		}
		controls.add(end);
		List<Point> points=new ArrayList<>();
		for(int segment=0;segment<4;segment++) {
			Point p0=controls.get(Math.max(0,segment-1)),p1=controls.get(segment),p2=controls.get(segment+1),p3=controls.get(Math.min(4,segment+2));
			int steps=(int)Math.ceil(p2.subtract(p1).length()/.55);
			for(int j=0;j<steps;j++) points.add(catmull(p0,p1,p2,p3,j/(double)steps));
		}
		points.add(end);
		List<Section> sections=new ArrayList<>();
		Point previousRight=side; double along=0;
		double baseRoll=((salt>>>5)&3)*Math.PI/6;
		for(int i=0;i<points.size();i++) {
			Point p=points.get(i);
			Point f=points.get(Math.min(points.size()-1,i+1)).subtract(points.get(Math.max(0,i-1))).unit();
			Point right=previousRight.subtract(f.scale(previousRight.dot(f))).unit(), up=f.cross(right).unit();
			previousRight=right;
			if(i>0) along+=p.subtract(points.get(i-1)).length();
			double roll=baseRoll+.28*facet(along/9,salt+2);
			Point rr=right.scale(Math.cos(roll)).add(up.scale(Math.sin(roll))), uu=up.scale(Math.cos(roll)).subtract(right.scale(Math.sin(roll)));
			double width=1.30+.36*facet(along/7,salt+3), aperture=.42+.10*facet(along/5,salt+4);
			sections.add(new Section(p,rr,uu,f,width,aperture,along));
		}
		return new Plan(a,b,sections,salt);
	}
	private static int compare(Node a,Node b) {
		int c=Integer.compare(a.tileX,b.tileX); if(c==0)c=Integer.compare(a.tileZ,b.tileZ); if(c==0)c=Integer.compare(a.y,b.y); return c;
	}
	private static Point catmull(Point a,Point b,Point c,Point d,double t) {
		return b.scale(2).add(c.subtract(a).scale(t)).add(a.scale(2).subtract(b.scale(5)).add(c.scale(4)).subtract(d).scale(t*t))
				.add(a.scale(-1).add(b.scale(3)).subtract(c.scale(3)).add(d).scale(t*t*t)).scale(.5);
	}
	static double mix(double a,double b,double t) { return a+(b-a)*t; }
	static boolean core(Point p,Point line,double ex,double ey,double ez) {
		return core(p.x, p.y, p.z, line.x, line.y, line.z, ex, ey, ez);
	}
	static boolean core(double px, double py, double pz, double dx, double dy, double dz, double ex, double ey, double ez) {
		double lo=0,hi=1;
		for(int axis=0;axis<3;axis++) {
			double v=axis==0?px:axis==1?py:pz,d=axis==0?dx:axis==1?dy:dz,e=axis==0?ex:axis==1?ey:ez;
			if(Math.abs(d)<1e-10) { if(Math.abs(v)>e)return false; }
			else { double a=(v-e)/d,b=(v+e)/d;lo=Math.max(lo,Math.min(a,b));hi=Math.min(hi,Math.max(a,b));if(lo>hi)return false; }
		}
		return true;
	}
	/** Continuous piecewise-linear fractures with patches measured in blocks, not cells. */
	static double facet(double t,long salt) {
		int i=(int)Math.floor(t); double f=t-i;
		return mix(unit(CliffRelief.hash(i,0,0,salt))*2-1,unit(CliffRelief.hash(i+1,0,0,salt))*2-1,f);
	}
	static double unit(long value) { return (value>>>11)*0x1.0p-53; }
}
